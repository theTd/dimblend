fn main() {
    #[cfg(windows)]
    {
        println!("cargo:rerun-if-changed=web-ui");
        println!("cargo:rerun-if-changed=assets/tray.ico");
        tauri_build::build();
    }
}
