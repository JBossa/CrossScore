//! Pruebas del modelo de dominio: los nombres de almacenamiento deben coincidir
//! con los del core Kotlin, porque la base de datos actual los guarda así.

use std::time::Duration;

use async_trait::async_trait;
use logros_model::{
    Account, AchievementKey, ConnectorError, GameDetail, GameKey, GameSummary, Platform,
    PlatformConnector, Progress, RaAwardKind, Tier, UNKNOWN_UNLOCK_TIME,
};

#[test]
fn platform_storage_names_match_kotlin_enum_names() {
    assert_eq!(
        Platform::ALL.map(|p| p.as_str()),
        ["PSN", "STEAM", "RETROACHIEVEMENTS", "XBOX"]
    );
    for p in Platform::ALL {
        assert_eq!(p.as_str().parse::<Platform>().unwrap(), p);
    }
    // Igual que `valueOf` en Kotlin: distingue mayúsculas.
    assert!("psn".parse::<Platform>().is_err());
}

#[test]
fn tier_and_award_names_match_kotlin() {
    assert_eq!(
        Tier::ALL.map(|t| t.as_str()),
        ["PLATINUM", "GOLD", "SILVER", "BRONZE"]
    );
    assert_eq!(
        RaAwardKind::ALL.map(|k| k.as_str()),
        [
            "BEATEN_SOFTCORE",
            "BEATEN_HARDCORE",
            "COMPLETED",
            "MASTERED"
        ]
    );
    for t in Tier::ALL {
        assert_eq!(t.as_str().parse::<Tier>().unwrap(), t);
    }
    for k in RaAwardKind::ALL {
        assert_eq!(k.as_str().parse::<RaAwardKind>().unwrap(), k);
    }
}

#[test]
fn unknown_unlock_time_is_epoch_zero() {
    assert_eq!(UNKNOWN_UNLOCK_TIME.timestamp_millis(), 0);
}

#[test]
fn connector_errors_never_echo_more_than_given() {
    assert_eq!(
        ConnectorError::Network("Timeout".into()).to_string(),
        "network (Timeout)"
    );
    assert_eq!(
        ConnectorError::RateLimited {
            retry_after_seconds: Some(30)
        }
        .to_string(),
        "rate limited"
    );
}

struct FakeConnector;

#[async_trait]
impl PlatformConnector for FakeConnector {
    fn platform(&self) -> Platform {
        Platform::Steam
    }
    async fn fetch_profile(&self) -> Result<Account, ConnectorError> {
        Err(ConnectorError::Unexpected("sin perfil".into()))
    }
    async fn fetch_games(&self) -> Result<Vec<GameSummary>, ConnectorError> {
        Ok(vec![])
    }
    async fn fetch_game_detail(&self, _game: &GameKey) -> Result<GameDetail, ConnectorError> {
        Err(ConnectorError::Unauthorized("caducado".into()))
    }
}

#[tokio::test]
async fn default_detail_pacing_is_zero() {
    let c: Box<dyn PlatformConnector> = Box::new(FakeConnector);
    assert_eq!(c.detail_pacing(), Duration::ZERO);
    assert!(c.fetch_games().await.unwrap().is_empty());
}

// Portadas de ModelTest.kt.

#[test]
fn game_key_equality() {
    assert_eq!(
        GameKey {
            platform: Platform::RetroAchievements,
            external_id: "1".into()
        },
        GameKey {
            platform: Platform::RetroAchievements,
            external_id: "1".into()
        },
    );
}

#[test]
fn achievement_key_with_different_game_is_not_equal() {
    let game = |id: &str| GameKey {
        platform: Platform::RetroAchievements,
        external_id: id.into(),
    };
    assert_ne!(
        AchievementKey {
            game: game("1"),
            external_id: "99".into()
        },
        AchievementKey {
            game: game("2"),
            external_id: "99".into()
        },
    );
}

#[test]
fn progress_percent_is_none_when_total_is_zero() {
    assert_eq!(Progress::new(0, 0).percent(), None);
    assert_eq!(Progress::new(1, 4).percent(), Some(25.0));
}
