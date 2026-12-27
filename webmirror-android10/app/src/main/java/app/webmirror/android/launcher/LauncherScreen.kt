package app.webmirror.android.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import android.text.format.DateFormat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import java.util.Date
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import app.webmirror.android.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.webmirror.android.MirrorService
import app.webmirror.android.box.BoxSession
import app.webmirror.android.box.BoxStarter
import app.webmirror.android.box.Hotspot
import app.webmirror.android.box.StartFlow

private val Background = Color(0xFF0D1014)
private val Accent = Color(0xFF1A73E8)
internal val Current = Color(0xFF7AB6FF)
internal val Muted = Color(0xFF8B95A3)
internal val Divider = Color(0xFF2A3038)
internal val Cell = Color(0xFF222933)
internal val Border = Color(0xFF56616F)
internal val SmallCell = Color(0xFF161A20)
internal val SmallBorder = Color(0xFF333B45)
internal val SmallText = Color(0xFFC3CAD3)
private const val MAX_FONT_SCALE = 1.1f

/**
 * Always dark, whatever the phone's theme: it is seen on the car screen. The font scale is capped so that the main
 * page fits the low landscape screen without scrolling.
 */
@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Accent, onPrimary = Color.White, background = Background, onBackground = Color.White,
        surface = Background, onSurface = Color.White,
    )
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_FONT_SCALE))) {
        MaterialTheme(colorScheme = scheme) { Surface(modifier = Modifier.fillMaxSize(), content = content) }
    }
}

@Composable
fun LauncherScreen(
    slots: List<Slot>,
    apps: List<AppEntry>?,
    onSlot: (Slot) -> Unit,
    onSlotHeld: (Slot) -> Unit,
    onAllApps: () -> Unit,
    onAbout: () -> Unit,
    onGrantPermission: () -> Unit,
    onHotspotSettings: () -> Unit,
) {
    val flow by BoxStarter.state.collectAsState()
    val hotspot by BoxStarter.hotspot.collectAsState()
    val service by MirrorService.state.collectAsState()
    var confirmStop by rememberSaveable { mutableStateOf(false) }
    val stopNote by BoxSession.stopNote.collectAsState()
    val context = LocalContext.current

    // Also while idle: a paused session, or one started elsewhere. While starting it cancels.
    val canStop = flow.phase != StartFlow.Phase.IDLE || service.running

    Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
        StatusBar(hotspot, service.viewerCount, canStop) { confirmStop = true }
        HorizontalDivider(color = Divider)
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val grid: @Composable (Modifier, Boolean) -> Unit = { modifier, small ->
                SlotGrid(slots, apps, small, onSlot, onSlotHeld, onAllApps, onAbout, modifier)
            }
            when (flow.phase) {
                StartFlow.Phase.IDLE -> {
                    Button(
                        onClick = { BoxStarter.start() },
                        modifier = Modifier.weight(0.44f).fillMaxHeight(),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("เริ่ม", fontSize = 56.sp, fontWeight = FontWeight.Bold)
                            if (service.running) {
                                Text(if (service.paused) "การสะท้อนจอพักอยู่" else "กำลังสะท้อนจออยู่", fontSize = 18.sp)
                            }
                            stopNote?.let {
                                val time = DateFormat.getTimeFormat(context).format(Date(it.atMs))
                                Text(it.text(time), fontSize = 16.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                    grid(Modifier.weight(0.56f).fillMaxHeight(), true)
                }
                StartFlow.Phase.STARTING -> Panel {
                    Text("กำลังเริ่ม", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StepRow("ตรวจสิทธิ์", StartFlow.Step.CHECK, flow.step)
                        StepRow("เปิด hotspot", StartFlow.Step.HOTSPOT, flow.step)
                        StepRow("เริ่มสะท้อนจอ", StartFlow.Step.CAPTURE, flow.step)
                    }
                }
                StartFlow.Phase.PROBLEM -> Panel { Problem(flow, onGrantPermission, onHotspotSettings) }
                StartFlow.Phase.READY -> grid(Modifier.weight(1f).fillMaxHeight(), false)
            }
        }
    }

    if (confirmStop && canStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("หยุดการทำงาน?") },
            text = { Text("การสะท้อนจอจะหยุด ถ้ากล่องเป็นคนเริ่ม hotspot จะปิดด้วย และต้องกดเริ่มใหม่ที่กล่อง", fontSize = 18.sp) },
            confirmButton = {
                Button(onClick = { confirmStop = false; BoxStarter.stop() }) { Text("หยุด", fontSize = 18.sp) }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("ไม่หยุด", fontSize = 18.sp) } },
        )
    }
}

@Composable
private fun StatusBar(hotspot: Hotspot.State, viewers: Int, canStop: Boolean, onStop: () -> Unit) {
    val status = rememberBoxStatus()
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(status.time, fontSize = 15.sp, maxLines = 1)
        StatusItem(R.drawable.ic_box_wifi, "hotspot " + hotspotText(hotspot))
        StatusItem(R.drawable.ic_box_screen, "จอรถ $viewers")
        StatusItem(R.drawable.ic_box_bolt, if (status.charging) "ไฟชาร์จ" else "ไม่ได้ชาร์จ", if (status.charging) Color.White else Muted)
        status.temperature?.let { StatusItem(R.drawable.ic_box_temp, "$it°C", description = "อุณหภูมิแบตเตอรี่ $it องศา") }
        Spacer(Modifier.weight(1f))
        Button(
            onClick = onStop,
            enabled = canStop,
            modifier = Modifier.height(44.dp),
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White, contentColor = Background,
                disabledContainerColor = Divider, disabledContentColor = Muted,
            ),
        ) { Text("หยุด", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun StatusItem(icon: Int, text: String, color: Color = Color.White, description: String? = null) {
    Row(
        modifier = if (description == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(painterResource(icon), null, modifier = Modifier.size(20.dp), tint = color)
        Text(text, fontSize = 15.sp, color = color, maxLines = 1)
    }
}

/** The five slots, and "all apps" sharing the last cell with "about", 3 x 2. [small] is the quieter grid beside the Start button. */
@Composable
private fun SlotGrid(
    slots: List<Slot>,
    apps: List<AppEntry>?,
    small: Boolean,
    onSlot: (Slot) -> Unit,
    onSlotHeld: (Slot) -> Unit,
    onAllApps: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier,
) {
    val packages = apps?.map { it.packageName }?.toSet()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in (0..slots.size).chunked(3)) {
            Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (i in row) {
                    val slot = slots.getOrNull(i)
                    val cell = Modifier.weight(1f).fillMaxHeight()
                    if (slot == null) {
                        // Fixed: holding it does nothing.
                        if (small) {
                            Column(modifier = cell, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HalfCell("แอปทั้งหมด", R.drawable.ic_box_all, true, Modifier.weight(1f).fillMaxWidth(), onAllApps)
                                HalfCell("เกี่ยวกับแอป", R.drawable.ic_box_info, true, Modifier.weight(1f).fillMaxWidth(), onAbout)
                            }
                        } else {
                            Row(modifier = cell, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HalfCell("แอปทั้งหมด", R.drawable.ic_box_all, false, Modifier.weight(1f).fillMaxHeight(), onAllApps)
                                HalfCell("เกี่ยวกับแอป", R.drawable.ic_box_info, false, Modifier.weight(1f).fillMaxHeight(), onAbout)
                            }
                        }
                    } else {
                        // A changed slot shows the app's own name and icon; the stored name stands in while it is gone.
                        val entry = slot.custom?.let { ref ->
                            apps?.firstOrNull { it.packageName == ref.packageName && it.activity == ref.activity }
                                ?: apps?.firstOrNull { it.packageName == ref.packageName }
                        }
                        AppCell(
                            entry?.label ?: slot.label, small, cell, onClick = { onSlot(slot) }, onHold = { onSlotHeld(slot) },
                            installed = slot.isInstalled(packages),
                        ) { size ->
                            val own = entry?.icon
                            when {
                                slot.custom == null -> LineIcon(defaultIcon(slot.default), size)
                                own != null -> Image(own, null, modifier = Modifier.size(size))
                                else -> LineIcon(R.drawable.ic_box_dot, size)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppCell(
    label: String,
    small: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
    installed: Boolean = true,
    icon: @Composable (Dp) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .alpha(if (installed) 1f else 0.4f)
            .clip(shape)
            .background(if (small) SmallCell else Cell)
            .border(2.dp, if (small) SmallBorder else Border, shape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "เปิด",
                onLongClickLabel = if (onHold == null) null else "เปลี่ยนแอปในช่องนี้",
                hapticFeedbackEnabled = onHold != null,
                onLongClick = onHold ?: {},
                onClick = onClick,
            )
            .semantics { if (!installed) stateDescription = "ยังไม่ได้ติดตั้ง" }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        icon(if (small) 30.dp else 52.dp)
        Text(
            label, fontSize = if (small) 17.sp else 26.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = if (small) SmallText else Color.White,
        )
    }
}

/** Half of a grid cell: the icon above the label, or beside it in the [small] grid, where the halves are stacked. */
@Composable
private fun HalfCell(label: String, icon: Int, small: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (small) 10.dp else 14.dp)
    val box = modifier.clip(shape).background(if (small) SmallCell else Cell)
        .border(2.dp, if (small) SmallBorder else Border, shape)
        .clickable(role = Role.Button, onClickLabel = "เปิด", onClick = onClick).padding(4.dp)
    val text: @Composable () -> Unit = {
        Text(
            // In dp: the half cell is only just wide enough, so the label must not grow with the phone's font size.
            label, fontSize = with(LocalDensity.current) { (if (small) 14.dp else 17.dp).toSp() },
            fontWeight = FontWeight.Bold, letterSpacing = 0.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = if (small) SmallText else Color.White,
        )
    }
    if (small) {
        Row(box, Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            LineIcon(icon, 18.dp)
            text()
        }
    } else {
        Column(box, Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            LineIcon(icon, 38.dp)
            text()
        }
    }
}

@Composable
private fun LineIcon(icon: Int, size: Dp) = Icon(painterResource(icon), null, modifier = Modifier.size(size))

private fun defaultIcon(app: DefaultApp) = when (app) {
    DefaultApp.MAP -> R.drawable.ic_box_map
    DefaultApp.VIDEO -> R.drawable.ic_box_video
    DefaultApp.MUSIC -> R.drawable.ic_box_music
    DefaultApp.CHAT -> R.drawable.ic_box_chat
    DefaultApp.WEB -> R.drawable.ic_box_web
}

/** Centred panel over the whole body; it scrolls only if something unusual (a long error) does not fit. */
@Composable
private fun RowScope.Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.weight(1f).align(Alignment.CenterVertically).verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun StepRow(label: String, step: StartFlow.Step, current: StartFlow.Step) {
    val now = step == current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.width(40.dp), contentAlignment = Alignment.CenterStart) {
            if (now) CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Current, strokeWidth = 3.dp)
            else if (step < current) LineIcon(R.drawable.ic_box_check, 28.dp)
            else Icon(painterResource(R.drawable.ic_box_dot), null, modifier = Modifier.size(28.dp), tint = Muted)
        }
        Text(
            label, fontSize = 24.sp, fontWeight = if (now) FontWeight.Bold else FontWeight.Normal,
            color = if (now) Current else if (step < current) Color.White else Muted,
        )
    }
}

@Composable
private fun Problem(flow: StartFlow.State, onGrantPermission: () -> Unit, onHotspotSettings: () -> Unit) {
    val problem = flow.problem ?: return
    val step = when (flow.step) {
        StartFlow.Step.CHECK -> "ตรวจสิทธิ์"
        StartFlow.Step.HOTSPOT -> "เปิด hotspot"
        else -> "เริ่มสะท้อนจอ"
    }
    Icon(painterResource(R.drawable.ic_box_warn), null, modifier = Modifier.size(40.dp))
    Text("ติดขั้น \"$step\"", fontSize = 28.sp, fontWeight = FontWeight.Bold)
    val sentence = when (problem) {
        StartFlow.Problem.NO_WRITE_PERMISSION ->
            "ยังไม่มีสิทธิ์แก้การตั้งค่าระบบ กด \"ให้สิทธิ์\" หรือกด \"เปิดหน้า hotspot\" เพื่อเปิดเอง แล้วกดย้อนกลับ"
        StartFlow.Problem.HOTSPOT_FAILED ->
            "กล่องเปิด hotspot เองไม่สำเร็จ กด \"เปิดหน้า hotspot\" เปิดเอง แล้วกดย้อนกลับ กล่องจะเริ่มต่อเอง"
        StartFlow.Problem.CAPTURE_REFUSED -> "ยังไม่ได้อนุญาตให้จับภาพหน้าจอ กด \"ลองอีกครั้ง\" แล้วกดอนุญาต"
        StartFlow.Problem.SERVER_FAILED -> "เริ่มสะท้อนจอไม่สำเร็จ กด \"ลองอีกครั้ง\""
    }
    Text(sentence, fontSize = 20.sp, textAlign = TextAlign.Center)
    flow.serverError?.let { Text(it, fontSize = 15.sp, color = Muted, textAlign = TextAlign.Center) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        when (problem) {
            StartFlow.Problem.NO_WRITE_PERMISSION -> {
                Action("ให้สิทธิ์", onGrantPermission)
                Action("เปิดหน้า hotspot", onHotspotSettings)
            }
            StartFlow.Problem.HOTSPOT_FAILED -> {
                Action("เปิดหน้า hotspot", onHotspotSettings)
                Action("ลองอีกครั้ง") { BoxStarter.retry() }
            }
            StartFlow.Problem.CAPTURE_REFUSED, StartFlow.Problem.SERVER_FAILED -> Action("ลองอีกครั้ง") { BoxStarter.retry() }
        }
    }
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, shape = RoundedCornerShape(12.dp)) { Text(label, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
}

private fun hotspotText(state: Hotspot.State) = when (state) {
    Hotspot.State.ON -> "เปิด"
    Hotspot.State.OFF -> "ปิด"
    Hotspot.State.TURNING_ON -> "กำลังเปิด"
    Hotspot.State.TURNING_OFF -> "กำลังปิด"
    Hotspot.State.UNKNOWN -> "ไม่ทราบ"
}
