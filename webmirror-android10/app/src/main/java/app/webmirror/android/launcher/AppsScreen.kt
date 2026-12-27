package app.webmirror.android.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.webmirror.android.R

/** All apps, or with [slot] the picker for that slot: large rows in two columns. */
@Composable
fun AppsScreen(
    apps: List<AppEntry>?,
    slot: Slot?,
    offerHome: Boolean,
    onApp: (AppEntry) -> Unit,
    onUseDefault: () -> Unit,
    onDeviceSettings: () -> Unit,
    onMirrorSettings: () -> Unit,
    onAbout: () -> Unit,
    onSetHome: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (slot == null) "แอปทั้งหมด" else "เลือกแอปสำหรับช่อง \"${slot.label}\"",
                modifier = Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (slot == null && offerHome) TextButton(onClick = onSetHome) { Text("ตั้งเป็นหน้าโฮม", fontSize = 15.sp) }
            if (slot != null) HeaderButton("ใช้แอปเดิม", onUseDefault)
            HeaderButton(if (slot == null) "ปิด" else "ยกเลิก", onClose)
        }
        if (slot != null && !slot.isInstalled(apps?.map { it.packageName }?.toSet())) {
            Text("แอป \"${slot.label}\" ยังไม่ได้ติดตั้ง เลือกแอปอื่นได้", fontSize = 18.sp, color = Color(0xFFFFD54A))
        }
        if (apps == null) {
            Box(modifier = Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(apps.orEmpty(), key = { it.packageName + "/" + it.activity }) { app ->
                AppRow(app.label, { onApp(app) }) { app.icon?.let { Image(it, null, modifier = Modifier.size(40.dp)) } }
            }
            // The device's settings are an app of their own too, so the picker does not need these rows.
            if (slot == null) {
                item { AppRow("การตั้งค่าเครื่อง", onDeviceSettings) { RowIcon(R.drawable.ic_box_settings) } }
                item { AppRow("ตั้งค่า WebMirror", onMirrorSettings) { RowIcon(R.drawable.ic_box_screen) } }
                item { AppRow("เกี่ยวกับแอป", onAbout) { RowIcon(R.drawable.ic_box_info) } }
            }
        }
    }
}

@Composable
internal fun HeaderButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onClick, modifier = modifier.height(48.dp), shape = RoundedCornerShape(8.dp)) {
        Text(label, fontSize = 17.sp, color = Color.White)
    }
}

@Composable
private fun RowIcon(icon: Int) = Icon(painterResource(icon), null, modifier = Modifier.size(32.dp))

@Composable
private fun AppRow(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier.fillMaxWidth().height(68.dp).clip(shape).background(Color(0xFF222933))
            .border(2.dp, Color(0xFF56616F), shape).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) { icon() }
        Text(label, fontSize = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
