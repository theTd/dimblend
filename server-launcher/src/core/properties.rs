use std::io::{self, Read};
use std::path::Path;

use super::error::{AppError, AppResult};
use super::paths::{check_no_links, open_regular_path};
use super::txn::atomic_write;
use super::types::{Difficulty, GameSettings};

#[derive(Debug, Clone)]
struct Entry {
    raw: String,
    pair: Option<(String, String)>,
}

#[derive(Debug, Clone)]
pub struct Properties {
    entries: Vec<Entry>,
    line_ending: &'static str,
    latin1: bool,
}

impl Default for Properties {
    fn default() -> Self {
        Self {
            entries: Vec::new(),
            line_ending: "\n",
            latin1: false,
        }
    }
}

impl Properties {
    pub fn parse(text: &str) -> AppResult<Self> {
        let mut result = Self::default();
        if let Some(index) = text.find(['\r', '\n']) {
            result.line_ending = if text[index..].starts_with("\r\n") {
                "\r\n"
            } else if text.as_bytes()[index] == b'\r' {
                "\r"
            } else {
                "\n"
            };
        }
        let mut lines = PhysicalLines(text);
        while let Some((raw, line)) = lines.next() {
            let content = line.trim_start_matches(property_space);
            let mut raw = raw.to_owned();
            let pair = if content.is_empty() || content.starts_with(['#', '!']) {
                None
            } else {
                let mut logical = content.to_owned();
                while logical
                    .as_bytes()
                    .iter()
                    .rev()
                    .take_while(|&&b| b == b'\\')
                    .count()
                    % 2
                    == 1
                {
                    logical.pop();
                    let Some((next_raw, next_line)) = lines.next() else {
                        break;
                    };
                    raw.push_str(next_raw);
                    logical.push_str(next_line.trim_start_matches(property_space));
                }
                Some(parse_pair(&logical)?)
            };
            result.entries.push(Entry { raw, pair });
        }
        Ok(result)
    }

    pub fn from_bytes(bytes: &[u8]) -> AppResult<Self> {
        match std::str::from_utf8(bytes) {
            Ok(text) => Self::parse(text),
            Err(_) => {
                let mut props =
                    Self::parse(&bytes.iter().copied().map(char::from).collect::<String>())?;
                props.latin1 = true;
                Ok(props)
            }
        }
    }

    pub fn load(path: &Path) -> AppResult<Self> {
        let mut bytes = Vec::new();
        open_regular_path(path)?.read_to_end(&mut bytes)?;
        Self::from_bytes(&bytes)
    }

    pub fn get(&self, key: &str) -> Option<&str> {
        self.entries
            .iter()
            .rev()
            .filter_map(|entry| entry.pair.as_ref())
            .find_map(|(name, value)| (name == key).then_some(value.as_str()))
    }

    pub fn set(&mut self, key: &str, value: &str) {
        let raw = format!(
            "{}={}",
            escape(key, true, self.latin1),
            escape(value, false, self.latin1)
        );
        let pair = Some((key.into(), value.into()));
        if let Some(entry) = self
            .entries
            .iter_mut()
            .rev()
            .find(|entry| entry.pair.as_ref().is_some_and(|(name, _)| name == key))
        {
            if entry.pair == pair {
                return;
            }
            let ending = entry
                .raw
                .strip_suffix("\r\n")
                .map(|_| "\r\n")
                .or_else(|| entry.raw.ends_with('\n').then_some("\n"))
                .or_else(|| entry.raw.ends_with('\r').then_some("\r"))
                .unwrap_or("");
            *entry = Entry {
                raw: raw + ending,
                pair,
            };
            return;
        }
        if let Some(last) = self.entries.last_mut() {
            if !last.raw.ends_with(['\r', '\n']) {
                // An odd trailing backslash on a property at EOF was ignored by Java.
                // A blank continuation line preserves its meaning when appending.
                if last.pair.is_some()
                    && last
                        .raw
                        .as_bytes()
                        .iter()
                        .rev()
                        .take_while(|&&b| b == b'\\')
                        .count()
                        % 2
                        == 1
                {
                    last.raw.push_str(self.line_ending);
                }
                last.raw.push_str(self.line_ending);
            } else if last.pair.is_some() {
                let tail = last
                    .raw
                    .strip_suffix("\r\n")
                    .or_else(|| last.raw.strip_suffix(['\r', '\n']))
                    .unwrap_or_default();
                if tail
                    .as_bytes()
                    .iter()
                    .rev()
                    .take_while(|&&b| b == b'\\')
                    .count()
                    % 2
                    == 1
                {
                    last.raw.push_str(self.line_ending);
                }
            }
        }
        self.entries.push(Entry {
            raw: raw + self.line_ending,
            pair,
        });
    }

    pub fn to_bytes(&self) -> Vec<u8> {
        let text = self.to_string();
        if self.latin1 {
            text.chars().map(|ch| ch as u8).collect()
        } else {
            text.into_bytes()
        }
    }

    pub fn save(&self, path: &Path) -> AppResult<()> {
        atomic_write(path, &self.to_bytes())
    }

    pub fn set_game_settings(&mut self, game: &GameSettings) -> AppResult<()> {
        game.validate()?;
        let difficulty = match game.difficulty {
            Difficulty::Peaceful => "peaceful",
            Difficulty::Easy => "easy",
            Difficulty::Normal => "normal",
            Difficulty::Hard => "hard",
        };
        self.set("server-port", &game.server_port.to_string());
        self.set("motd", &game.motd);
        self.set("max-players", &game.max_players.to_string());
        self.set("view-distance", &game.view_distance.to_string());
        self.set("simulation-distance", &game.simulation_distance.to_string());
        self.set("difficulty", difficulty);
        self.set(
            "online-mode",
            if game.online_mode { "true" } else { "false" },
        );
        Ok(())
    }
}

impl std::fmt::Display for Properties {
    fn fmt(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        for entry in &self.entries {
            formatter.write_str(&entry.raw)?;
        }
        Ok(())
    }
}

struct PhysicalLines<'a>(&'a str);

impl<'a> Iterator for PhysicalLines<'a> {
    type Item = (&'a str, &'a str);

    fn next(&mut self) -> Option<Self::Item> {
        if self.0.is_empty() {
            return None;
        }
        let content_end = self.0.find(['\n', '\r']).unwrap_or(self.0.len());
        let ending = &self.0[content_end..];
        let ending_len = if ending.starts_with("\r\n") {
            2
        } else {
            usize::from(!ending.is_empty())
        };
        let (raw, rest) = self.0.split_at(content_end + ending_len);
        self.0 = rest;
        Some((raw, &raw[..content_end]))
    }
}

fn property_space(ch: char) -> bool {
    matches!(ch, ' ' | '\t' | '\u{000c}')
}

fn parse_pair(line: &str) -> AppResult<(String, String)> {
    let mut escaped = false;
    let mut key_end = line.len();
    for (index, ch) in line.char_indices() {
        if !escaped && (property_space(ch) || matches!(ch, '=' | ':')) {
            key_end = index;
            break;
        }
        escaped = ch == '\\' && !escaped;
    }
    let value = line[key_end..].trim_start_matches(property_space);
    let value = value
        .strip_prefix(['=', ':'])
        .unwrap_or(value)
        .trim_start_matches(property_space);
    Ok((unescape(&line[..key_end])?, unescape(value)?))
}

fn unescape(input: &str) -> AppResult<String> {
    let mut units = Vec::new();
    let mut chars = input.chars();
    while let Some(ch) = chars.next() {
        let literal = if ch == '\\' {
            match chars.next() {
                Some('u') => {
                    let mut unit = 0;
                    for _ in 0..4 {
                        let digit =
                            chars.next().and_then(|ch| ch.to_digit(16)).ok_or_else(|| {
                                AppError::new("INVALID_SETTINGS", "Properties Unicode 转义无效")
                            })?;
                        unit = (unit << 4) | digit as u16;
                    }
                    units.push(unit);
                    continue;
                }
                Some('t') => '\t',
                Some('r') => '\r',
                Some('n') => '\n',
                Some('f') => '\u{000c}',
                Some(literal) => literal,
                None => break,
            }
        } else {
            ch
        };
        units.extend_from_slice(literal.encode_utf16(&mut [0; 2]));
    }
    Ok(String::from_utf16_lossy(&units))
}

fn escape(input: &str, key: bool, latin1: bool) -> String {
    use std::fmt::Write as _;
    let mut output = String::new();
    for (index, ch) in input.chars().enumerate() {
        match ch {
            ' ' if key || index == 0 => output.push_str("\\ "),
            '\\' | '=' | ':' | '#' | '!' => {
                output.push('\\');
                output.push(ch);
            }
            '\t' => output.push_str("\\t"),
            '\r' => output.push_str("\\r"),
            '\n' => output.push_str("\\n"),
            '\u{000c}' => output.push_str("\\f"),
            ch if ch.is_control() || (latin1 && u32::from(ch) > 255) => {
                for unit in ch.encode_utf16(&mut [0; 2]) {
                    write!(output, "\\u{unit:04X}").expect("write to String");
                }
            }
            ch => output.push(ch),
        }
    }
    output
}

pub fn read_eula(path: &Path) -> AppResult<bool> {
    check_no_links(path)?;
    if !path.try_exists()? {
        return Ok(false);
    }
    Ok(Properties::load(path)?
        .get("eula")
        .is_some_and(|value| value.eq_ignore_ascii_case("true")))
}

/// Called only after the administrator has explicitly accepted the EULA.
pub fn write_eula(path: &Path, accepted: bool) -> AppResult<()> {
    if !accepted {
        return Err(AppError::new("EULA_REQUIRED", "请先同意 Minecraft EULA"));
    }
    check_no_links(path)?;
    let mut properties = match std::fs::symlink_metadata(path) {
        Ok(_) => Properties::load(path)?,
        Err(error) if error.kind() == io::ErrorKind::NotFound => Properties::default(),
        Err(error) => return Err(error.into()),
    };
    properties.set("eula", "true");
    properties.save(path)
}
