use serde::{Deserialize, Serialize};

use super::error::{AppError, AppResult};
use super::properties::Properties;

pub const LOCKED_PROPERTIES: [(&str, &str); 5] = [
    ("level-type", "dimblend:rotating"),
    ("allow-flight", "true"),
    ("max-tick-time", "120000"),
    ("spawn-protection", "0"),
    ("level-name", "world"),
];

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Guardrails {
    pub level_type: String,
    pub allow_flight: bool,
    pub max_tick_time: u32,
    pub spawn_protection: u32,
    pub level_name: String,
}

impl Default for Guardrails {
    fn default() -> Self {
        Self {
            level_type: LOCKED_PROPERTIES[0].1.into(),
            allow_flight: LOCKED_PROPERTIES[1].1 == "true",
            max_tick_time: LOCKED_PROPERTIES[2].1.parse().expect("numeric lock"),
            spawn_protection: LOCKED_PROPERTIES[3].1.parse().expect("numeric lock"),
            level_name: LOCKED_PROPERTIES[4].1.into(),
        }
    }
}

impl Guardrails {
    pub fn verify(properties: &Properties) -> AppResult<()> {
        let mismatches = LOCKED_PROPERTIES
            .into_iter()
            .filter_map(|(key, value)| {
                (properties.get(key) != Some(value)).then_some(key.to_owned())
            })
            .collect::<Vec<_>>();
        if mismatches.is_empty() {
            return Ok(());
        }
        Err(AppError::new(
            "GUARDRAIL",
            format!("请应用锁定值：{}", mismatches.join("、")),
        )
        .with_field(&mismatches[0]))
    }

    pub fn enforce(properties: &mut Properties) {
        for (key, value) in LOCKED_PROPERTIES {
            properties.set(key, value);
        }
    }
}
