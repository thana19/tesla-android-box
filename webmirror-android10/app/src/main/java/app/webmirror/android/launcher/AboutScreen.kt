package app.webmirror.android.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.webmirror.android.BuildConfig
import app.webmirror.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SOURCE_URL = "https://github.com/thana19/tesla-android-box"
private const val GUIDE_URL = "https://thana.in.th/post/tesla-android-box"
private const val FACEBOOK_URL = "https://www.facebook.com/samongkol"
private const val LINE_URL = "https://lin.ee/88SvELs"
private const val UPSTREAM_URL = "https://github.com/danyk20/WebMirror"

/** Software the app is built with; [asset] is its licence text in assets/licenses. */
internal data class Library(val name: String, val licence: String, val asset: String)

internal val LIBRARIES = listOf(
    Library("WebMirror", "MIT", "webmirror.txt"),
    Library("NanoHTTPD 2.3.1", "BSD-3-Clause", "nanohttpd.txt"),
    Library("Concentus 1.0.2", "BSD-3-Clause", "concentus.txt"),
    Library("ZXing 3.5.4", "Apache 2.0", "zxing.txt"),
    Library("AndroidX และ Jetpack Compose", "Apache 2.0", "androidx.txt"),
    Library("Kotlin และ kotlinx", "Apache 2.0", "kotlin.txt"),
)

/** Credits, contacts and licences. A tapped library shows its licence text in the same page. */
@Composable
fun AboutScreen(onOpenUrl: (String) -> Unit, onEmail: () -> Unit, onClose: () -> Unit) {
    var openAsset by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept here, so that the position survives a visit to a licence.
    val leftScroll = rememberScrollState()
    val rightScroll = rememberScrollState()
    // Registered after the activity's handler, so it wins while a licence is open.
    BackHandler(enabled = openAsset != null) { openAsset = null }
    val library = LIBRARIES.find { it.asset == openAsset }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                library?.name ?: "เกี่ยวกับแอป",
                modifier = Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (library == null) HeaderButton("ปิด", onClose) else HeaderButton("ย้อนกลับ", { openAsset = null })
        }
        if (library != null) {
            LicenceText(library.asset, Modifier.fillMaxWidth().weight(1f))
        } else {
            Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BoxWithConstraints(modifier = Modifier.width(190.dp).fillMaxHeight()) {
                    // At least as high as the page, so the buttons sit at the bottom; scrolls when it does not fit.
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(leftScroll).heightIn(min = maxHeight),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppIdentity()
                        AppButtons(onOpenUrl)
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rightScroll).padding(end = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AuthorCard(onOpenUrl, onEmail)
                    UpstreamCard(onOpenUrl)
                    Heading("ซอฟต์แวร์โอเพนซอร์สที่ใช้")
                    LibraryList { openAsset = it.asset }
                    Heading("ความปลอดภัย")
                    Text(
                        "คนขับห้ามดูหรือแตะจอที่สะท้อนขณะขับ ใช้สำหรับผู้โดยสารหรือตอนจอดเท่านั้น",
                        fontSize = 16.sp, lineHeight = 26.sp,
                    )
                    Text(
                        "Tesla, YouTube, LINE, Chrome และชื่ออื่น ๆ เป็นเครื่องหมายการค้าของเจ้าของแต่ละราย " +
                            "แอปนี้ไม่เกี่ยวข้องกับ Tesla",
                        modifier = Modifier.padding(bottom = 4.dp), fontSize = 14.sp, lineHeight = 23.sp, color = Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppIdentity() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.padding(bottom = 4.dp).size(64.dp).clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1E4FD8)),
            contentAlignment = Alignment.Center,
        ) {
            // The adaptive-icon canvas is 108 wide, of which a launcher shows the middle 72.
            Image(painterResource(R.drawable.ic_launcher_foreground), null, modifier = Modifier.requiredSize(96.dp))
        }
        Text("WebMirror A10", fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
        Text("รุ่น ${BuildConfig.VERSION_NAME}", fontSize = 15.sp, lineHeight = 22.sp, color = Muted)
        Text("สัญญาอนุญาต MIT", fontSize = 15.sp, lineHeight = 22.sp, color = Muted)
    }
}

@Composable
private fun AppButtons(onOpenUrl: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { onOpenUrl(SOURCE_URL) },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(8.dp),
        ) { Text("ซอร์สโค้ด", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        HeaderButton("วิธีใช้งาน", { onOpenUrl(GUIDE_URL) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun AuthorCard(onOpenUrl: (String) -> Unit, onEmail: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier.fillMaxWidth().background(Cell, shape).border(2.dp, Border, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("พัฒนารุ่นสำหรับกล่องในรถโดย", fontSize = 14.sp, lineHeight = 22.sp, color = Current)
            Text("Thana Chantrapong", fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp)
            Text("เพิ่มหน้าหลักปุ่มใหญ่ เริ่มด้วยปุ่มเดียว หยุดเอง และแก้ปัญหาบน Android 10", fontSize = 15.sp, lineHeight = 24.sp)
            FlowRow(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LinkButton("thana.j@gmail.com", 6.dp, onEmail)
                LinkButton("Facebook สมองกล", 6.dp) { onOpenUrl(FACEBOOK_URL) }
            }
        }
        Column(modifier = Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painterResource(R.drawable.line_official_qr),
                contentDescription = "QR code สำหรับเพิ่มเพื่อน LINE Official สมองกล",
                modifier = Modifier.size(110.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { onOpenUrl(LINE_URL) }
                    .background(Color.White).padding(6.dp),
            )
            Text(
                "LINE: สมองกล", modifier = Modifier.padding(top = 4.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                lineHeight = 21.sp, textAlign = TextAlign.Center,
            )
            Text("@448aaegb", fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun UpstreamCard(onOpenUrl: (String) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier.fillMaxWidth().background(SmallCell, shape).border(1.dp, SmallBorder, shape)
            .padding(horizontal = 15.dp, vertical = 13.dp),
    ) {
        Text("สร้างต่อจาก", fontSize = 14.sp, lineHeight = 22.sp, color = Muted)
        Text("WebMirror โดย Daniel Košč", fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp)
        Text("ขอบคุณที่เปิดซอร์สให้พัฒนาต่อได้", fontSize = 15.sp, lineHeight = 24.sp, color = SmallText)
        Box(modifier = Modifier.padding(vertical = 8.dp)) {
            LinkButton("github.com/danyk20/WebMirror", 14.dp) { onOpenUrl(UPSTREAM_URL) }
        }
        Text(
            "รุ่นนี้ไม่ใช่แอปทางการของ WebMirror ถ้าพบปัญหา แจ้งที่ GitHub ของรุ่นนี้",
            fontSize = 15.sp, lineHeight = 24.sp, color = SmallText,
        )
    }
}

@Composable
private fun LinkButton(label: String, sidePadding: Dp, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Border),
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = 4.dp),
    ) { Text(label, fontSize = 15.sp, color = Current) }
}

@Composable
private fun ColumnScope.Heading(text: String) = Text(
    text, modifier = Modifier.padding(top = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp,
)

@Composable
private fun LibraryList(onOpen: (Library) -> Unit) {
    Column {
        HorizontalDivider(color = Divider)
        for (library in LIBRARIES) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(library) }
                    .heightIn(min = 52.dp).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(library.name, modifier = Modifier.weight(1f), fontSize = 16.sp)
                Text(library.licence, fontSize = 15.sp, color = Muted)
                Icon(painterResource(R.drawable.ic_box_chevron), null, modifier = Modifier.size(18.dp), tint = Muted)
            }
            HorizontalDivider(color = Divider)
        }
    }
}

/** The licence text, line by line, so that the long Apache ones scroll smoothly. */
@Composable
private fun LicenceText(asset: String, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val lines by produceState<List<String>?>(null, asset) {
        value = withContext(Dispatchers.IO) {
            runCatching { assets.open("licenses/$asset").bufferedReader().use { it.readLines() } }
                .getOrElse { listOf("อ่านข้อความสัญญาอนุญาตไม่ได้") }
        }
    }
    // Outside the check below: a restored position must not be lost while the text is still loading.
    val state = rememberLazyListState()
    val shape = RoundedCornerShape(10.dp)
    Box(modifier = modifier.background(SmallCell, shape).border(1.dp, SmallBorder, shape).padding(1.dp)) {
        lines?.let { text ->
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                items(text) { line ->
                    Text(line, fontSize = 14.sp, lineHeight = 22.sp, fontFamily = FontFamily.Monospace, color = SmallText)
                }
            }
        }
    }
}
