package dev.logros.ui.tierlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.logros.core.art.GameArt
import dev.logros.core.model.GameKey
import dev.logros.data.repo.TierListView
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.focusHalo
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.CoverArt
import dev.logros.ui.games.GameListViewModel
import dev.logros.ui.games.catalog.foldGameTitle
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape

@Composable
internal fun TierListAddGameSheet(
    view: TierListView,
    library: GameListViewModel,
    art: Map<GameKey, GameArt>,
    onAdd: (GameKey) -> Unit,
    onDismiss: () -> Unit,
) {
    val games by remember(library) { library.libraryGames() }.collectAsState(emptyList())
    val candidates = remember(games, view) {
        val included = (view.tiers.flatMap { it.games } + view.unranked).mapTo(mutableSetOf()) { it.game.key }
        games.filterNot { it.key in included }.map { it to foldGameTitle(it.title) }.sortedBy { it.second }
    }
    var query by remember { mutableStateOf("") }
    var limit by remember(query) { mutableStateOf(20) }
    val matches = remember(query, candidates) {
        val terms = foldGameTitle(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        candidates.filter { (_, title) -> terms.all { it in title } }
    }
    BottomSheet(true, onDismiss, "Añadir juego") {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, label = { Text("Buscar en la biblioteca") },
            colors = fieldColors(), singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        if (matches.isEmpty()) Text(TierListTexts.addGameEmpty(query), color = Logros.palette.textMuted)
        matches.take(limit).forEach { (game, _) ->
            Row(
                Modifier.fillMaxWidth().focusHalo(TileShape).clickable { onAdd(game.key) }.padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val image = art[game.key]
                CoverArt(game.title, image?.portraitThumbUrl ?: image?.portraitUrl, game.coverUrl,
                    Modifier.size(38.dp, 57.dp).clip(TileShape))
                Column(Modifier.padding(start = 12.dp)) {
                    Text(game.title, color = Logros.palette.text)
                    Text(TierListTexts.platformLabel(game.key.platform), color = Logros.palette.textMuted)
                }
            }
        }
        if (limit < matches.size) PadButton("Mostrar más", { limit += 20 })
    }
}
