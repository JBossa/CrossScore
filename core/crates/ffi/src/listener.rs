//! Avisos reactivos desde el core hacia las interfaces de plataforma.

use logros_store::ChangeTopic;

use crate::types::SyncState;

/// Tema de datos que ha cambiado tras una escritura confirmada en el almacenamiento.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Enum)]
pub enum DataTopic {
    Accounts,
    Games,
    Achievements,
    SyncState,
    SyncErrors,
    GameArt,
    ProfileSnapshots,
    Settings,
}

impl From<ChangeTopic> for DataTopic {
    fn from(topic: ChangeTopic) -> Self {
        match topic {
            ChangeTopic::Accounts => Self::Accounts,
            ChangeTopic::Games => Self::Games,
            ChangeTopic::Achievements => Self::Achievements,
            ChangeTopic::SyncState => Self::SyncState,
            ChangeTopic::SyncErrors => Self::SyncErrors,
            ChangeTopic::GameArt => Self::GameArt,
            ChangeTopic::ProfileSnapshots => Self::ProfileSnapshots,
            ChangeTopic::Settings => Self::Settings,
        }
    }
}

/// Callback de plataforma para recibir avisos de cambio de datos y de estado de sincronización.
#[uniffi::export(callback_interface)]
pub trait CoreListener: Send + Sync {
    fn on_data_changed(&self, topics: Vec<DataTopic>);
    fn on_sync_state(&self, state: SyncState);
}
