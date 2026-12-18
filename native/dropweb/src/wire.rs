//! What the page and the sender say on a drop stream, kept free of browser types so it can be tested on the host.

/// What the sender accepted: the whole size, where its bytes start, the token naming the file as it is now, and the file name.
#[derive(Debug, PartialEq, Eq)]
pub struct Head {
    pub size: u64,
    pub start: u64,
    pub token: String,
    pub name: String,
}

#[derive(Debug, PartialEq, Eq)]
pub enum Reply {
    Ok(Head),
    No(String),
}


pub fn request_v1(id: &str, secret: &str) -> String {
    format!("v1\n{id}\n{secret}")
}

/// Offset 0 with no token is a first try that also asks the sender for the file token.
pub fn request_v2(id: &str, secret: &str, offset: u64, token: &str) -> String {
    format!("v2\n{id}\n{secret}\n{offset}\n{token}")
}

fn bad() -> String {
    "bad reply".into()
}

fn token_ok(token: &str) -> bool {
    token.is_empty() || (token.len() == 64 && token.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b)))
}

/// The reply to a `v2` request: `ok`, size, start, token, name (name last, so it can hold anything), or `no` and a reason.
pub fn parse_reply_v2(text: &str) -> Result<Reply, String> {
    let mut parts = text.splitn(5, '\n');
    match parts.next() {
        Some("ok") => {
            let size: u64 = parts.next().and_then(|v| v.parse().ok()).ok_or_else(bad)?;
            let start: u64 = parts.next().and_then(|v| v.parse().ok()).ok_or_else(bad)?;
            let token = parts.next().ok_or_else(bad)?;
            let name = parts.next().ok_or_else(bad)?;
            if start > size || !token_ok(token) {
                return Err(bad());
            }
            Ok(Reply::Ok(Head { size, start, token: token.into(), name: name.into() }))
        }
        Some("no") => parts.next().map(|code| Reply::No(code.into())).ok_or_else(bad),
        _ => Err(bad()),
    }
}

/// The reply to a `v1` request: `ok`, size, name, or `no` and a reason. The bytes start at zero.
pub fn parse_reply_v1(text: &str) -> Result<Reply, String> {
    let mut parts = text.splitn(3, '\n');
    match parts.next() {
        Some("ok") => {
            let size: u64 = parts.next().and_then(|v| v.parse().ok()).ok_or_else(bad)?;
            let name = parts.next().ok_or_else(bad)?;
            Ok(Reply::Ok(Head { size, start: 0, token: String::new(), name: name.into() }))
        }
        Some("no") => parts.next().map(|code| Reply::No(code.into())).ok_or_else(bad),
        _ => Err(bad()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const TOKEN: &str = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    #[test]
    fn a_first_try_and_a_resume_are_both_v2_requests() {
        assert_eq!(request_v2("id", "secret", 0, ""), "v2\nid\nsecret\n0\n");
        assert_eq!(request_v2("id", "secret", 1234, TOKEN), format!("v2\nid\nsecret\n1234\n{TOKEN}"));
    }

    #[test]
    fn the_old_request_is_unchanged() {
        assert_eq!(request_v1("id", "secret"), "v1\nid\nsecret");
    }

    #[test]
    fn a_v2_reply_carries_the_start_and_the_token() {
        let text = format!("ok\n700000\n1000\n{TOKEN}\nmovie.mp4");
        assert_eq!(
            parse_reply_v2(&text),
            Ok(Reply::Ok(Head { size: 700000, start: 1000, token: TOKEN.into(), name: "movie.mp4".into() }))
        );
    }

    #[test]
    fn a_name_with_line_breaks_stays_whole() {
        let text = format!("ok\n5\n0\n{TOKEN}\na\nb");
        match parse_reply_v2(&text) {
            Ok(Reply::Ok(head)) => assert_eq!(head.name, "a\nb"),
            other => panic!("unexpected {other:?}"),
        }
    }

    #[test]
    fn a_sender_with_no_file_token_still_answers() {
        assert_eq!(
            parse_reply_v2("ok\n5\n0\n\nf.bin"),
            Ok(Reply::Ok(Head { size: 5, start: 0, token: String::new(), name: "f.bin".into() }))
        );
    }

    #[test]
    fn a_start_past_the_size_is_a_bad_reply() {
        assert_eq!(parse_reply_v2("ok\n5\n6\n\nf.bin"), Err("bad reply".into()));
    }

    #[test]
    fn a_token_that_is_not_hex_is_a_bad_reply() {
        assert_eq!(parse_reply_v2("ok\n5\n0\nnot-a-token\nf.bin"), Err("bad reply".into()));
    }

    #[test]
    fn a_refusal_carries_its_reason() {
        assert_eq!(parse_reply_v2("no\nchanged"), Ok(Reply::No("changed".into())));
        assert_eq!(parse_reply_v1("no\nused"), Ok(Reply::No("used".into())));
    }

    #[test]
    fn the_old_reply_has_three_fields_and_starts_at_zero() {
        assert_eq!(
            parse_reply_v1("ok\n700000\nmovie.mp4"),
            Ok(Reply::Ok(Head { size: 700000, start: 0, token: String::new(), name: "movie.mp4".into() }))
        );
    }

    #[test]
    fn garbage_is_a_bad_reply() {
        assert_eq!(parse_reply_v2("hello"), Err("bad reply".into()));
        assert_eq!(parse_reply_v2("ok\nabc\n0\n\nf"), Err("bad reply".into()));
        assert_eq!(parse_reply_v1("ok\n5"), Err("bad reply".into()));
    }
}
