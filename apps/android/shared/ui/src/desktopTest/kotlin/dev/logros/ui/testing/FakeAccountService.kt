package dev.logros.ui.testing

import dev.logros.core.model.Platform
import dev.logros.data.link.AccountService
import dev.logros.data.link.LinkResult
import dev.logros.data.link.XboxLinkStep

/** Servicio de cuentas falso para pruebas de interfaz y ViewModels; nunca depende de la red. */
class FakeAccountService(
    var onLinkRa: suspend (username: String, apiKey: String) -> LinkResult = { _, _ -> LinkResult.Ok },
    var onLinkSteam: suspend (profileInput: String, apiKey: String) -> LinkResult = { _, _ -> LinkResult.Ok },
    var onLinkPsnWithNpsso: suspend (input: String) -> LinkResult = { LinkResult.Ok },
    var onLinkPsnWithCode: suspend (code: String) -> LinkResult = { LinkResult.Ok },
    var onStartXboxLink: suspend () -> XboxLinkStep = {
        XboxLinkStep.ShowCode(
            userCode = "ABCD1234",
            uri = "https://www.microsoft.com/link",
            prefilledUri = "https://www.microsoft.com/link?otc=ABCD1234",
        )
    },
    var onFinishXboxLink: suspend () -> LinkResult = { LinkResult.Ok },
    var onUnlink: suspend (Platform) -> LinkResult = { LinkResult.Ok },
) : AccountService {
    val raCalls = mutableListOf<Pair<String, String>>()
    val steamCalls = mutableListOf<Pair<String, String>>()
    val psnNpssoCalls = mutableListOf<String>()
    val psnCodeCalls = mutableListOf<String>()
    var xboxStartCalls = 0
    var xboxFinishCalls = 0
    val unlinkCalls = mutableListOf<Platform>()

    override suspend fun linkRetroAchievements(username: String, apiKey: String): LinkResult {
        raCalls += username to apiKey
        return onLinkRa(username, apiKey)
    }

    override suspend fun linkSteam(profileInput: String, apiKey: String): LinkResult {
        steamCalls += profileInput to apiKey
        return onLinkSteam(profileInput, apiKey)
    }

    override suspend fun linkPsnWithNpsso(input: String): LinkResult {
        psnNpssoCalls += input
        return onLinkPsnWithNpsso(input)
    }

    override suspend fun linkPsnWithCode(code: String): LinkResult {
        psnCodeCalls += code
        return onLinkPsnWithCode(code)
    }

    override suspend fun startXboxLink(): XboxLinkStep {
        xboxStartCalls++
        return onStartXboxLink()
    }

    override suspend fun finishXboxLink(): LinkResult {
        xboxFinishCalls++
        return onFinishXboxLink()
    }

    override suspend fun unlink(platform: Platform): LinkResult {
        unlinkCalls += platform
        return onUnlink(platform)
    }
}
