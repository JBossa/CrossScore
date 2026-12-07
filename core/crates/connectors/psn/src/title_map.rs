use std::collections::HashMap;
use std::sync::{Mutex, PoisonError};

use async_trait::async_trait;

/// Guarda las listas de trofeos por título, incluidos los títulos sin listas.
#[async_trait]
pub trait PsnTitleMapStore: Send + Sync {
    async fn load(&self) -> HashMap<String, Vec<String>>;
    async fn save(&self, map: HashMap<String, Vec<String>>);
}

/// Almacén en memoria para la vinculación y las pruebas.
#[derive(Default)]
pub struct MemoryPsnTitleMapStore {
    current: Mutex<HashMap<String, Vec<String>>>,
}

impl MemoryPsnTitleMapStore {
    pub fn new(initial: HashMap<String, Vec<String>>) -> Self {
        Self {
            current: Mutex::new(initial),
        }
    }
}

#[async_trait]
impl PsnTitleMapStore for MemoryPsnTitleMapStore {
    async fn load(&self) -> HashMap<String, Vec<String>> {
        self.current
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }

    async fn save(&self, map: HashMap<String, Vec<String>>) {
        *self.current.lock().unwrap_or_else(PoisonError::into_inner) = map;
    }
}
