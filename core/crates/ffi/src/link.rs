//! Operaciones de vinculación y desvinculación de cuentas en [`LogrosCore`].

use std::sync::Arc;

use crate::cancel::CancelToken;
use crate::core::LogrosCore;
use crate::error::CoreError;
use crate::types::{LinkResult, Platform, XboxLinkStep};

#[uniffi::export]
impl LogrosCore {
    /// Valida y vincula una cuenta de RetroAchievements.
    pub fn link_retroachievements(
        &self,
        username: String,
        api_key: String,
        cancel: Arc<CancelToken>,
    ) -> Result<LinkResult, CoreError> {
        let linker = Arc::clone(&self.linker);
        self.run_cancellable(&cancel, async move {
            linker.link_retroachievements(&username, &api_key).await
        })
        .map(Into::into)
    }

    /// Resuelve el perfil de Steam, valida visibilidad de juegos y guarda las credenciales.
    pub fn link_steam(
        &self,
        profile_input: String,
        api_key: String,
        cancel: Arc<CancelToken>,
    ) -> Result<LinkResult, CoreError> {
        let linker = Arc::clone(&self.linker);
        self.run_cancellable(&cancel, async move {
            linker.link_steam(&profile_input, &api_key).await
        })
        .map(Into::into)
    }

    /// Vincula PlayStation Network a partir de un código NPSSO.
    pub fn link_psn_with_npsso(
        &self,
        input: String,
        cancel: Arc<CancelToken>,
    ) -> Result<LinkResult, CoreError> {
        let linker = Arc::clone(&self.linker);
        self.run_cancellable(
            &cancel,
            async move { linker.link_psn_with_npsso(&input).await },
        )
        .map(Into::into)
    }

    /// Vincula PlayStation Network a partir de un código de redirección OAuth.
    pub fn link_psn_with_code(
        &self,
        code: String,
        cancel: Arc<CancelToken>,
    ) -> Result<LinkResult, CoreError> {
        let linker = Arc::clone(&self.linker);
        self.run_cancellable(
            &cancel,
            async move { linker.link_psn_with_code(&code).await },
        )
        .map(Into::into)
    }

    /// Inicia el flujo de código de dispositivo de Xbox Live.
    pub fn start_xbox_link(&self, cancel: Arc<CancelToken>) -> Result<XboxLinkStep, CoreError> {
        let linker = Arc::clone(&self.linker);
        self.run_cancellable(&cancel, async move { linker.start_xbox_link().await })
            .map(Into::into)
    }

    /// Espera la confirmación del usuario en Microsoft, autoriza XSTS y guarda la sesión de Xbox.
    pub fn finish_xbox_link(&self, cancel: Arc<CancelToken>) -> Result<LinkResult, CoreError> {
        let linker = Arc::clone(&self.linker);
        self.run_cancellable(&cancel, async move { linker.finish_xbox_link().await })
            .map(Into::into)
    }

    /// Desvincula una plataforma borrando sus secretos, datos locales y preferencias asociadas.
    pub fn unlink(&self, platform: Platform) -> Result<LinkResult, CoreError> {
        let linker = Arc::clone(&self.linker);
        let cancel = CancelToken::new();
        self.run_cancellable(&cancel, async move { linker.unlink(platform.into()).await })
            .map(Into::into)
    }
}
