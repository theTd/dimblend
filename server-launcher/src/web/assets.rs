use axum::{
    body::Body,
    http::{StatusCode, header},
    response::{IntoResponse, Response},
};
use rust_embed::RustEmbed;

#[derive(RustEmbed)]
#[folder = "web-ui/"]
struct Embedded;

pub(crate) fn index() -> Option<Response> {
    asset("index.html")
}

pub(crate) fn static_file(path: &str) -> Option<Response> {
    if path == "index.html" || path.split('/').any(|part| matches!(part, "" | "." | "..")) {
        return None;
    }
    asset(path)
}

fn asset(path: &str) -> Option<Response> {
    let file = Embedded::get(path)?;
    let media_type = match path.rsplit_once('.')?.1 {
        "html" if path == "index.html" => "text/html; charset=utf-8",
        "css" => "text/css; charset=utf-8",
        "js" => "application/javascript; charset=utf-8",
        "svg" => "image/svg+xml",
        "png" => "image/png",
        "webp" => "image/webp",
        "ico" => "image/x-icon",
        "woff2" => "font/woff2",
        _ => return None,
    };
    let hash: String = file
        .metadata
        .sha256_hash()
        .iter()
        .map(|byte| format!("{byte:02x}"))
        .collect();
    let immutable = path
        .rsplit('/')
        .next()?
        .split(['.', '-'])
        .any(|part| part.len() >= 12 && hash.starts_with(part));
    let mut response = (
        StatusCode::OK,
        [(header::CONTENT_TYPE, media_type)],
        Body::from(file.data),
    )
        .into_response();
    if immutable {
        response.headers_mut().insert(
            header::CACHE_CONTROL,
            "public, max-age=31536000, immutable"
                .parse()
                .expect("static cache header"),
        );
    }
    Some(response)
}
