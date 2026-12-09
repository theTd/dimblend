use std::collections::BTreeMap;
use std::io::Read;
use std::path::{Path, PathBuf};

use crate::core::config::{G1_BALANCED_FLAGS, initial_heap_mib};
use crate::core::paths::{checked_join, open_regular, validate_relative_path};
use crate::core::txn::atomic_write;
use crate::core::{AppError, AppResult};

pub const INSTALL_ARGS: &str = "libraries/net/neoforged/neoforge/21.1.249";
pub const BOOTSTRAP: &str = "cpw.mods.bootstraplauncher.BootstrapLauncher";
const FLAGS: [(&str, &str); 5] = [
    ("--launchTarget", "forgeserver"),
    ("--fml.neoForgeVersion", "21.1.249"),
    ("--fml.fmlVersion", "4.0.44"),
    ("--fml.mcVersion", "1.21.1"),
    ("--fml.neoFormVersion", "20240808.144430"),
];
pub const REQUIRED_JARS: [&str; 4] = [
    "libraries/net/minecraft/server/1.21.1-20240808.144430/server-1.21.1-20240808.144430-srg.jar",
    "libraries/net/minecraft/server/1.21.1-20240808.144430/server-1.21.1-20240808.144430-extra.jar",
    "libraries/net/neoforged/neoforge/21.1.249/neoforge-21.1.249-server.jar",
    "libraries/net/neoforged/neoforge/21.1.249/neoforge-21.1.249-universal.jar",
];

fn invalid(message: &str) -> AppError {
    AppError::new("PACK_VERSION", message)
}

pub fn tokenize(text: &str) -> AppResult<Vec<String>> {
    let mut tokens = Vec::new();
    let mut chars = text.chars().peekable();
    let mut token = String::new();
    let mut active = false;
    let mut quote = None;
    while let Some(ch) = chars.next() {
        if ch == '\0' {
            return Err(invalid("Java 参数含 NUL"));
        }
        if let Some(delimiter) = quote {
            if ch == delimiter {
                quote = None;
            } else if ch == '\\' {
                let Some(escaped) = chars.next() else {
                    // The launcher discards a token with a pending escape at EOF.
                    return Ok(tokens);
                };
                match escaped {
                    '\r' | '\n' => {
                        if escaped == '\r' && chars.peek() == Some(&'\n') {
                            chars.next();
                        }
                        while chars
                            .peek()
                            .is_some_and(|ch| matches!(ch, ' ' | '\t' | '\u{000c}'))
                        {
                            chars.next();
                        }
                    }
                    'n' => token.push('\n'),
                    'r' => token.push('\r'),
                    't' => token.push('\t'),
                    'f' => token.push('\u{000c}'),
                    '\0' => return Err(invalid("Java 参数含 NUL")),
                    other => token.push(other),
                }
            } else if matches!(ch, '\r' | '\n') {
                tokens.push(std::mem::take(&mut token));
                active = false;
                quote = None;
            } else {
                token.push(ch);
            }
            continue;
        }

        match ch {
            '"' | '\'' => {
                active = true;
                quote = Some(ch);
            }
            '#' => {
                token.clear();
                active = false;
                while let Some(c) = chars.next() {
                    if matches!(c, '\n' | '\r') {
                        break;
                    }
                }
            }
            c if matches!(c, ' ' | '\t' | '\u{000c}' | '\r' | '\n') => {
                if active {
                    tokens.push(std::mem::take(&mut token));
                    active = false;
                }
            }
            other => {
                token.push(other);
                active = true;
            }
        }
    }
    if active {
        tokens.push(token);
    }
    Ok(tokens)
}

pub fn server_args(tokens: &[String]) -> AppResult<(&[String], Vec<String>)> {
    let main = tokens
        .iter()
        .position(|s| s == BOOTSTRAP)
        .ok_or_else(|| invalid("缺少 NeoForge BootstrapLauncher"))?;
    let args = &tokens[main + 1..];
    let args = if args
        .last()
        .is_some_and(|arg| matches!(arg.as_str(), "nogui" | "--nogui"))
    {
        &args[..args.len() - 1]
    } else {
        args
    };
    let parsed: BTreeMap<_, _> = args
        .chunks_exact(2)
        .map(|pair| (pair[0].as_str(), pair[1].as_str()))
        .collect();
    if args.len() != FLAGS.len() * 2
        || FLAGS
            .iter()
            .any(|(flag, value)| parsed.get(flag) != Some(value))
    {
        return Err(invalid("NeoForge 专用服务端参数版本不匹配"));
    }
    let program = [BOOTSTRAP]
        .into_iter()
        .chain(FLAGS.into_iter().flat_map(|(flag, value)| [flag, value]))
        .chain(["nogui"])
        .map(str::to_owned)
        .collect();
    Ok((&tokens[..main], program))
}

#[derive(Debug)]
pub struct ProductionRuntime {
    pub vm_args: Vec<String>,
    pub legacy: Vec<String>,
    pub modules: Vec<String>,
    pub program: Vec<String>,
}

pub fn production_runtime(server: &Path) -> AppResult<ProductionRuntime> {
    let platform = if cfg!(windows) {
        ("win_args.txt", ';')
    } else {
        ("unix_args.txt", ':')
    };
    let path = format!("{INSTALL_ARGS}/{}", platform.0);
    let mut text = String::new();
    open_regular(server, &path)?
        .take(super::zip::MAX_METADATA + 1)
        .read_to_string(&mut text)?;
    if text.len() as u64 > super::zip::MAX_METADATA {
        return Err(super::zip::limit());
    }
    let runtime = parse_runtime(&text, platform.1)?;
    let missing: Vec<_> = runtime
        .modules
        .iter()
        .chain(&runtime.legacy)
        .map(String::as_str)
        .chain(REQUIRED_JARS)
        .filter(|path| open_regular(server, path).is_err())
        .map(str::to_owned)
        .collect();
    if !missing.is_empty() {
        return Err(invalid("NeoForge 服务端运行库不完整").with_paths(missing));
    }
    Ok(runtime)
}

pub fn parse_runtime(text: &str, separator: char) -> AppResult<ProductionRuntime> {
    let tokens = tokenize(text)?;
    let (vm_args, program) = server_args(&tokens)?;
    let mut runtime = ProductionRuntime {
        vm_args: Vec::new(),
        legacy: Vec::new(),
        modules: Vec::new(),
        program,
    };
    let paths = |value: &str| {
        value
            .split(separator)
            .map(|part| {
                if !part.starts_with("libraries/")
                    || !part.ends_with(".jar")
                    || part.contains([';', ':'])
                {
                    return Err(invalid("JVM 库路径不在 libraries 内"));
                }
                validate_relative_path(part)?;
                Ok(part.to_owned())
            })
            .collect::<AppResult<Vec<String>>>()
    };
    let mut iterator = vm_args.iter();
    while let Some(option) = iterator.next() {
        match option.as_str() {
            "-p" | "--module-path" if runtime.modules.is_empty() => {
                runtime.modules = paths(
                    iterator
                        .next()
                        .ok_or_else(|| invalid("缺少 JVM 模块路径"))?,
                )?;
                runtime.vm_args.extend([
                    "-p".into(),
                    runtime.modules.join(if cfg!(windows) { ";" } else { ":" }),
                ]);
            }
            "--add-modules" | "--add-opens" | "--add-exports" => {
                let value = iterator
                    .next()
                    .filter(|value| !value.starts_with(['-', '@']))
                    .ok_or_else(|| invalid("JVM 模块选项无效"))?;
                runtime.vm_args.extend([option.clone(), value.clone()]);
            }
            _ if option.starts_with("-DlegacyClassPath=") && runtime.legacy.is_empty() => {
                runtime.legacy = paths(&option["-DlegacyClassPath=".len()..])?;
            }
            _ if option.starts_with("-DlibraryDirectory=")
                || option.starts_with("-DignoreList=") => {}
            "-Djava.net.preferIPv6Addresses=system"
            | "-Dfml.pluginLayerLibraries="
            | "-Dfml.gameLayerLibraries=" => {
                runtime.vm_args.push(option.clone());
            }
            _ => return Err(invalid("安装器 JVM 参数出现意外选项")),
        }
    }
    if runtime.modules.is_empty() || runtime.legacy.is_empty() {
        return Err(invalid("安装器未声明模块路径或 legacy classpath"));
    }
    runtime.vm_args.push("-DlibraryDirectory=libraries".into());
    Ok(runtime)
}

pub fn quote(token: &str) -> AppResult<String> {
    if token.contains(['\0', '\r', '\n']) {
        return Err(invalid("Java 参数不能包含 NUL 或换行"));
    }
    Ok(format!(
        "\"{}\"",
        token.replace('\\', "\\\\").replace('"', "\\\"")
    ))
}

pub fn write_argfile(
    server: &Path,
    runtime: &ProductionRuntime,
    ram_mib: u64,
) -> AppResult<PathBuf> {
    let ignored = runtime
        .modules
        .iter()
        .map(|path| super::filters::basename(path))
        .collect::<Vec<_>>()
        .join(",");
    let args = [
        format!("-Xms{}m", initial_heap_mib(ram_mib)),
        format!("-Xmx{ram_mib}m"),
    ]
    .into_iter()
    .chain(G1_BALANCED_FLAGS.iter().copied().map(str::to_owned))
    .chain(
        [
            "-Djava.awt.headless=true",
            "-Dterminal.jline=false",
            "-Dterminal.ansi=false",
            "-Dfile.encoding=UTF-8",
            "-Duser.language=en",
            "-Duser.country=US",
        ]
        .into_iter()
        .map(str::to_owned),
    )
    .chain(runtime.vm_args.iter().cloned())
    .chain([
        format!("-DignoreList={ignored}"),
        "-DlegacyClassPath.file=legacy-classpath.txt".into(),
    ])
    .chain(runtime.program.iter().cloned())
    .map(|token| quote(&token))
    .collect::<AppResult<Vec<_>>>()?;
    atomic_write(
        &checked_join(server, "legacy-classpath.txt")?,
        (runtime.legacy.join("\n") + "\n").as_bytes(),
    )?;
    let argfile = checked_join(server, "server.args")?;
    atomic_write(&argfile, (args.join("\n") + "\n").as_bytes())?;
    Ok(argfile)
}
