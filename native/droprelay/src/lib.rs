//! FileApex relay: the stock iroh-relay server with one access rule.
//!
//! A connection is allowed when its client presents one of the configured shared tokens (paired devices, as before) or
//! when its endpoint id is a registered guest drop id (asked of the registry). Anything else is refused.

pub mod access;
pub mod config;
pub mod registry;
pub mod server;

/// Makes aws-lc-rs the process-wide rustls provider, so the relay's own https, the registry client and the tests all
/// offer and accept the hybrid X25519MLKEM768 group with classical X25519 as the fallback. Returns false when another
/// provider was already installed.
pub fn install_tls_provider() -> bool {
    rustls::crypto::aws_lc_rs::default_provider().install_default().is_ok()
}
