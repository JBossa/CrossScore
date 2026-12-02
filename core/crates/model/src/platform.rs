//! Enumeraciones que se guardan en la base de datos por su nombre.
//!
//! Los nombres de almacenamiento son los de los `enum` de Kotlin (`Platform.PSN.name`, …):
//! la base de datos actual los guarda así y el core en Rust debe leerla sin migrar.

use std::fmt;
use std::str::FromStr;

/// Nombre de almacenamiento que no corresponde a ninguna variante.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
#[error("variante desconocida: {0}")]
pub struct UnknownVariant(pub String);

macro_rules! storage_enum {
    ($(#[$meta:meta])* $name:ident [$count:literal] { $($variant:ident => $text:literal),+ $(,)? }) => {
        $(#[$meta])*
        #[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
        pub enum $name { $($variant),+ }

        impl $name {
            /// Todas las variantes, en el mismo orden que en Kotlin.
            pub const ALL: [Self; $count] = [$(Self::$variant),+];

            /// Nombre con el que se guarda en la base de datos.
            pub const fn as_str(&self) -> &'static str {
                match self { $(Self::$variant => $text),+ }
            }
        }

        impl FromStr for $name {
            type Err = UnknownVariant;

            fn from_str(s: &str) -> Result<Self, Self::Err> {
                match s {
                    $($text => Ok(Self::$variant),)+
                    other => Err(UnknownVariant(other.to_owned())),
                }
            }
        }

        impl fmt::Display for $name {
            fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
                f.write_str(self.as_str())
            }
        }
    };
}

storage_enum!(
    /// Plataforma de logros.
    Platform [4] {
        Psn => "PSN",
        Steam => "STEAM",
        RetroAchievements => "RETROACHIEVEMENTS",
        Xbox => "XBOX",
    }
);

storage_enum!(
    /// Rango de un trofeo de PlayStation.
    Tier [4] {
        Platinum => "PLATINUM",
        Gold => "GOLD",
        Silver => "SILVER",
        Bronze => "BRONZE",
    }
);

storage_enum!(
    /// Premio de RetroAchievements por juego.
    RaAwardKind [4] {
        BeatenSoftcore => "BEATEN_SOFTCORE",
        BeatenHardcore => "BEATEN_HARDCORE",
        Completed => "COMPLETED",
        Mastered => "MASTERED",
    }
);
