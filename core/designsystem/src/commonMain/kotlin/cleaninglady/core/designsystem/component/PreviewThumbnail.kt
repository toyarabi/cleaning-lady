package cleaninglady.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.ClShapes
import cleaninglady.core.designsystem.CleaningLadyTheme

/** What a detail panel's small preview shows. */
sealed interface Thumbnail {
    data object Loading : Thumbnail
    class Image(val bitmap: ImageBitmap) : Thumbnail

    /** A document's first page. */
    class Page(val bitmap: ImageBitmap) : Thumbnail

    /** The start of a text file. */
    data class Text(val text: String) : Thumbnail

    /** Nothing to show: the large type icon stands in. */
    data object None : Thumbnail
}


/** The 200dp preview at the top of a detail panel, with the file's type icon in the corner. */
@Composable
fun PreviewThumbnail(thumbnail: Thumbnail, badge: FileTypeBadge, modifier: Modifier = Modifier) {
    val shape = ClShapes.Card
    Box(
        modifier.fillMaxWidth().height(200.dp).clip(shape).background(ClColors.NeutralPill).border(1.dp, ClColors.Border, shape),
        contentAlignment = Alignment.Center,
    ) {
        when (thumbnail) {
            is Thumbnail.Page -> ThumbnailImage { Image(thumbnail.bitmap, contentDescription = "First page", contentScale = ContentScale.Fit) }
            is Thumbnail.Image -> ThumbnailImage { Image(thumbnail.bitmap, contentDescription = "Image", contentScale = ContentScale.Fit) }
            is Thumbnail.Text -> Box(
                Modifier
                    .padding(start = 36.dp)
                    .size(132.dp, 172.dp)
                    .shadow(2.dp, ClShapes.Small)
                    .background(ClColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                Text(thumbnail.text, style = CleaningLadyTheme.typography.monoTiny.copy(fontSize = 6.sp, lineHeight = 8.sp), overflow = TextOverflow.Clip)
            }
            Thumbnail.Loading -> Spinner()
            Thumbnail.None -> FileTypeIcon(badge.label, badge.color, Modifier.scale(2.4f))
        }
        if (thumbnail !is Thumbnail.None && thumbnail !is Thumbnail.Loading) {
            FileTypeIcon(badge.label, badge.color, Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
    }
}

@Composable
private fun BoxScope.ThumbnailImage(content: @Composable () -> Unit) {
    Box(Modifier.matchParentSize().padding(start = 52.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
        content()
    }
}
