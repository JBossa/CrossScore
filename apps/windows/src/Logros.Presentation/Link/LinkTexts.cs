// Textos de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/RaLinkScreen.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/SteamLinkScreen.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/PsnLinkScreen.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/PsnWebLogin.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/XboxLinkScreen.kt.
namespace Logros.Presentation.Link;

public static class LinkTexts
{
    public const string Back = "Volver";
    public const string Link = "Vincular";
    public const string Cancel = "Cancelar";

    public const string RaTitle = "Vincular RetroAchievements";
    public const string RaUsername = "Usuario";
    public const string RaApiKey = "Clave web";
    public const string RaApiKeyHelp = "Tu clave web está en Configuración → Keys";
    public const string RaOpenSettings = "Abrir configuración";
    public const string RaSettingsUrl = "https://retroachievements.org/settings";

    public const string SteamTitle = "Vincular Steam";
    public const string SteamProfile = "Perfil de Steam (URL o usuario)";
    public const string SteamApiKey = "Clave de Steam Web API";
    public const string SteamApiKeyHelp = "Registra la clave con cualquier nombre de dominio, por ejemplo localhost. " +
        "Además, los detalles de juego de tu perfil deben ser públicos.";
    public const string SteamApiKeyUrl = "https://steamcommunity.com/dev/apikey";
    public const string SteamOpenApiKey = "Obtener clave: " + SteamApiKeyUrl;

    public const string PsnTitle = "Vincular PlayStation";
    public const string PsnWebLogin = "Iniciar sesión con PlayStation";
    public const string PsnNpssoAlternative = "O bien, con el código NPSSO:";
    public const string PsnNpssoStep1 = "1. Inicia sesión en playstation.com con tu navegador.";
    public const string PsnNpssoStep2 = "2. Abre la página del código.";
    public const string PsnNpssoStep3 = "3. Copia el valor de npsso y pégalo aquí.";
    public const string PsnNpssoStep4 = "4. Pulsa Vincular.";
    public const string PsnOpenPlayStation = "Abrir playstation.com";
    public const string PsnOpenNpssoPage = "Abrir página del código";
    public const string PsnNpsso = "Código NPSSO";
    public const string PsnWebLoginIncompleteMessage =
        "PlayStation no completó el inicio de sesión. Inténtalo de nuevo o usa el código NPSSO.";

    public const string XboxTitle = "Vincular Xbox";
    public const string XboxStart = "Iniciar sesión con Microsoft";
    public const string XboxRequestingCode = "Pidiendo el código…";
    public const string XboxCodeHelp =
        "Abre la página de Microsoft con el código ya puesto, o entra en microsoft.com/link desde tu móvil y escribe este código";
    public const string XboxOpenCodePage = "Abrir microsoft.com/link (con el código ya puesto)";
    public const string XboxCopyCode = "Copiar código";
    public const string XboxCodeCopied = "Código copiado";
    public const string XboxWaitingForConfirmation = "Esperando confirmación…";
}
