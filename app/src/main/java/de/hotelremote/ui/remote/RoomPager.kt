package de.hotelremote.ui.remote

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hotelremote.R
import de.hotelremote.data.RoomPage
import de.hotelremote.ui.theme.RemoteColors
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Name des Geräts bzw. der Wischseite („TV“, „Receiver“, „Klima“, „Ventilator“). */
@get:StringRes
val RoomPage.nameRes: Int
    get() = when (this) {
        RoomPage.TV -> R.string.room_page_tv
        RoomPage.BOX -> R.string.room_page_box
        RoomPage.AC -> R.string.room_page_ac
        RoomPage.FAN -> R.string.room_page_fan
    }

/** Wischseite eines Geräts im Raum. */
internal class RoomPageContent(val page: RoomPage, val content: @Composable () -> Unit)

private val Gap = 8.dp
private val PageSpacing = 24.dp

/**
 * Wischseiten der Geräte (in der Reihenfolge von [pages]) unter der gemeinsamen Kopfzeile, darüber antippbare
 * Chips mit den Gerätenamen. Die Reihenfolge folgt der Leserichtung. Zuerst gezeigt wird [initial] (fehlt die
 * Seite, die erste); jede neue Seite meldet [onPage]. Solange eine Haltetaste gedrückt ist ([SwipeLock]), blättert
 * Wischen nicht; Tasten senden hier erst beim Loslassen ohne Wischen.
 */
@Composable
internal fun RoomPager(
    roomId: String,
    pages: List<RoomPageContent>,
    initial: RoomPage?,
    onPage: (RoomPage) -> Unit,
    modifier: Modifier,
) {
    val order = pages.map { it.page }
    key(roomId, order) {
        val pager = rememberPagerState(initialPage = order.indexOf(initial).coerceAtLeast(0)) { order.size }
        val lock = remember { SwipeLock() }
        val scope = rememberCoroutineScope()
        val report by rememberUpdatedState(onPage)
        LaunchedEffect(pager) {
            snapshotFlow { pager.settledPage }.drop(1).collect { report(order[it]) }
        }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(Gap)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap, Alignment.CenterHorizontally)) {
                order.forEachIndexed { index, page ->
                    PageChip(
                        text = stringResource(page.nameRes),
                        tag = "page_" + page.name.lowercase(),
                        selected = pager.currentPage == index,
                        modifier = Modifier.weight(1f, fill = false),
                    ) { scope.launch { pager.animateScrollToPage(index) } }
                }
            }
            CompositionLocalProvider(LocalSwipeLock provides lock) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxWidth().weight(1f).testTag("room_pager"),
                    pageSpacing = PageSpacing,
                    userScrollEnabled = !lock.locked,
                ) { index ->
                    pages[index].content()
                }
            }
        }
    }
}

@Composable
private fun PageChip(text: String, tag: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(
        text,
        color = RemoteColors.KeyText.copy(alpha = if (selected) 1f else 0.55f),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .testTag(tag)
            .semantics { this.selected = selected }
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .background(Color.White.copy(alpha = if (selected) 0.14f else 0.04f))
            .padding(horizontal = 14.dp, vertical = 4.dp),
    )
}
