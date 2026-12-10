//! The relay's https port negotiates the hybrid X25519MLKEM768 group with a client that offers it and plain X25519 with one that does not.

use std::net::TcpStream;
use std::sync::Arc;

use droprelay::config::Config;
use iroh_relay::server::Server;
use rustls::crypto::aws_lc_rs;
use rustls::pki_types::{CertificateDer, ServerName};
use rustls::{ClientConfig, ClientConnection, NamedGroup, RootCertStore};

fn negotiated_group(port: u16, cert: &CertificateDer<'static>, hybrid: bool) -> NamedGroup {
    let mut provider = aws_lc_rs::default_provider();
    if !hybrid {
        provider.kx_groups = vec![aws_lc_rs::kx_group::X25519];
    }
    let mut roots = RootCertStore::empty();
    roots.add(cert.clone()).unwrap();
    let config = ClientConfig::builder_with_provider(Arc::new(provider))
        .with_protocol_versions(&[&rustls::version::TLS13])
        .unwrap()
        .with_root_certificates(roots)
        .with_no_client_auth();
    let mut connection = ClientConnection::new(Arc::new(config), ServerName::try_from("localhost").unwrap()).unwrap();
    let mut socket = TcpStream::connect(("127.0.0.1", port)).unwrap();
    while connection.is_handshaking() {
        connection.complete_io(&mut socket).unwrap();
    }
    connection.negotiated_key_exchange_group().unwrap().name()
}

#[tokio::test(flavor = "multi_thread")]
async fn the_relay_negotiates_hybrid_with_a_hybrid_client_and_x25519_with_a_classical_one() {
    droprelay::install_tls_provider();
    let cert = rcgen::generate_simple_self_signed(vec!["localhost".to_string()]).unwrap();
    let dir = tempfile::tempdir().unwrap();
    std::fs::write(dir.path().join("default.crt"), cert.cert.pem()).unwrap();
    std::fs::write(dir.path().join("default.key"), cert.key_pair.serialize_pem()).unwrap();
    let text = format!(
        r#"
http_bind_addr = "127.0.0.1:0"

[tls]
https_bind_addr = "127.0.0.1:0"
cert_mode = "Manual"
cert_dir = "{}"

[access]
shared_token = ["paired-device-token"]

[drop]
registry_url = "https://registry.invalid/check"
"#,
        dir.path().display()
    );
    let server = Server::spawn(droprelay::server::build(Config::parse(&text).unwrap()).await.unwrap()).await.unwrap();
    let port = server.https_addr().unwrap().port();
    let der = CertificateDer::from(cert.cert.der().to_vec());

    let hybrid = tokio::task::spawn_blocking({
        let der = der.clone();
        move || negotiated_group(port, &der, true)
    })
    .await
    .unwrap();
    let classical = tokio::task::spawn_blocking(move || negotiated_group(port, &der, false)).await.unwrap();

    assert_eq!(hybrid, NamedGroup::X25519MLKEM768, "a hybrid client must get the post-quantum group");
    assert_eq!(classical, NamedGroup::X25519, "a classical client must still connect over X25519");
}
