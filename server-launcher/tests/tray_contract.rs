use std::{
    net::{Ipv4Addr, TcpListener},
    path::Path,
    process::Output,
    time::Duration,
};

use tokio::{process::Command, time::timeout};
use traintripworld_server_launcher::core::{DataPaths, LauncherConfig, config::WebConfig};

fn test_paths(root: &Path) -> DataPaths {
    let paths = DataPaths::new(root).unwrap();
    paths.create_layout().unwrap();
    paths
}

fn launcher() -> Command {
    let mut command = Command::new(env!("CARGO_BIN_EXE_traintripworld-server-launcher"));
    command.kill_on_drop(true);
    command
}

async fn output(mut command: Command) -> Output {
    timeout(Duration::from_secs(10), command.output())
        .await
        .expect("CLI failed to exit without a tray")
        .unwrap()
}

#[tokio::test]
async fn no_tray_keeps_port_collision_exit_code_and_stderr() {
    let temp = tempfile::tempdir().unwrap();
    let paths = test_paths(temp.path());
    let occupied = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).unwrap();
    let port = occupied.local_addr().unwrap().port();
    // Leave --port absent to catch any accidental fallback in the headless path.
    let config = LauncherConfig {
        web: WebConfig {
            port,
            ..WebConfig::default()
        },
        ..LauncherConfig::default()
    };
    config.save(&paths.config).unwrap();
    let mut command = launcher();
    command.arg("--no-tray").arg("--data-dir").arg(&paths.root);
    let out = output(command).await;
    assert_eq!(out.status.code(), Some(1));
    assert_eq!(
        String::from_utf8_lossy(&out.stderr).trim_end(),
        "错误 [PORT_IN_USE]: 端口已占用"
    );
    assert!(out.stdout.is_empty());
}

#[tokio::test]
async fn bare_port_uses_the_explicit_headless_listener() {
    let temp = tempfile::tempdir().unwrap();
    let occupied = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).unwrap();
    let mut command = launcher();
    command
        .arg("--port")
        .arg(occupied.local_addr().unwrap().port().to_string())
        .arg("--data-dir")
        .arg(temp.path());
    let out = output(command).await;
    assert_eq!(out.status.code(), Some(1));
    assert!(String::from_utf8_lossy(&out.stderr).contains("[PORT_IN_USE]"));
}

#[tokio::test]
async fn bare_reset_password_forwards_to_the_running_daemon() {
    use tokio::sync::{mpsc, watch};
    use traintripworld_server_launcher::{
        core::DataDirLock,
        web::headless::{IpcListener, IpcReply, IpcRequest},
    };

    let temp = tempfile::tempdir().unwrap();
    let paths = test_paths(temp.path());
    let lock = DataDirLock::acquire(&paths).unwrap();
    let listener = IpcListener::bind(&paths, &lock).unwrap();
    let (quit, shutdown) = watch::channel(false);
    let (calls, mut receiver) = mpsc::channel(1);
    let server = tokio::spawn(listener.serve(calls, shutdown));
    let accept = async {
        let call = receiver.recv().await.unwrap();
        assert!(matches!(call.request, IpcRequest::ResetPassword));
        assert!(
            call.reply
                .send(IpcReply::Accepted {
                    operation_id: None,
                    panel_url: None,
                    setup_code: Some("TEST-SETUP-CODE".into()),
                })
                .is_ok()
        );
    };
    let mut command = launcher();
    command
        .arg("--reset-password")
        .arg("--data-dir")
        .arg(&paths.root);
    let (out, ()) = timeout(Duration::from_secs(12), async {
        tokio::join!(output(command), accept)
    })
    .await
    .unwrap();
    assert!(out.status.success(), "{:?}", out);
    assert!(String::from_utf8_lossy(&out.stdout).contains("一次性设置码 TEST-SETUP-CODE"));
    quit.send(true).unwrap();
    server.await.unwrap().unwrap();
}

#[test]
fn backups_diagnostics_export_uses_desktop_download_and_respects_cancellation() {
    let source = include_str!("../web-ui/js/screen-backups.js");
    assert!(source.lines().any(|line| {
        line.starts_with("import")
            && line.contains("downloadUrl")
            && line.contains("./api-client.js")
    }));
    let export = source
        .split_once("async function exportDiagnostics()")
        .unwrap()
        .1;
    let export = export.split_once("function stamp()").unwrap().0;
    assert!(export.contains("/diagnostics/${encodeURIComponent(done.result.download_id)}/file"));
    let mut lines = export.lines().map(str::trim);
    assert!(lines.any(|line| line.starts_with("if (await downloadUrl(path, ")));
    assert!(lines.next().unwrap().starts_with("toast('诊断包已导出'"));
    assert!(!export.contains("a.click()"));
}
