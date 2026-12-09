//! HTTP panel and platform adapters. Business state is owned by the daemon.

mod assets;
pub mod auth;
pub mod backend;
pub mod headless;
pub mod http;
pub mod socket_transport;
pub mod tray_state;
#[cfg(windows)]
pub mod tray_win;
pub mod ws;

pub use auth::{Auth, PasswordStore, WebEndpoint};
pub use backend::*;
pub use http::{WebState, router};
