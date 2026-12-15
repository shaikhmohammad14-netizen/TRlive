package com.trlive.app

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.*

fun nowMin(): Int {
    val c = Calendar.getInstance()
    val m = c[Calendar.HOUR_OF_DAY] * 60 + c[Calendar.MINUTE]
    return if (m < 120) m + 1440 else m
}

fun hm(t: Int) = "%02d:%02d".format((t / 60) % 24, t % 60)

data class Dep(
    val at: Int,
    val arr: Int,
    val fast: Boolean,
    val plat: Int,
    val cars: Int,
    val trainNo: String
)

data class TripRes(val leg: Leg, val deps: List<Dep>)

suspend fun trips(d: TrDao, legs: List<Leg>, filterFast: Int = 0, fromStartOfDay: Boolean = false): List<TripRes> {
    var curMin = if (fromStartOfDay) 240 else nowMin()
    val out = ArrayList<TripRes>()
    for (l in legs) {
        val stList = Router.byLine(l.line)
        val offSlow = Router.originOffset(stList, l.from, l.dir, false)
        val offFast = Router.originOffset(stList, l.from, l.dir, true)
        val minQuery = (curMin - offSlow - 15).coerceAtLeast(0)
        val rows = withContext(Dispatchers.IO) { d.next(l.line, l.dir, minQuery, 60) }
        val deps = rows.mapNotNull { r ->
            if (filterFast == 1 && !r.fast) return@mapNotNull null
            if (filterFast == 2 && r.fast) return@mapNotNull null
            val off = if (r.fast) offFast else offSlow
            val at = r.minute + off
            if (at < curMin) return@mapNotNull null
            val dur = Router.travelMin(l.from, l.to, r.fast)
            Dep(at, at + dur, r.fast, r.plat, r.cars, r.trainNo)
        }.take(8)
        out.add(TripRes(l, deps))
        curMin = (deps.firstOrNull()?.arr ?: curMin) + 4
    }
    return out
}

@Composable
fun App(dao: TrDao) {
    val ctx = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(UiState.lock) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val db = AppDb.get(ctx)
            val sp = ctx.getSharedPreferences("tt", 0)
            if (!sp.getBoolean("tt_v2", false)) {
                dao.clearStations()
                dao.clearDeps()
                Seed.run(db, ctx)
                sp.edit().putBoolean("tt_v2", true).apply()
            } else {
                Seed.run(db, ctx)
            }
            Router.all = dao.allStations()
            Live.learned = dao.towerCount()
        }
        ready = true
    }
    val d = LocalDensity.current
    val ms = when (UiState.mode) { Mode.KIDS -> 1.1f; Mode.SENIOR -> 1.25f; else -> 1f }
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * ms * UiState.textScale)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = RED, secondary = GREEN, background = Color.Black, surface = Color.Black)) {
            Box(Modifier.fillMaxSize().backdrop()) {
                when {
                    !ready -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        TrainLogo(96.dp)
                        Spacer(Modifier.height(14.dp))
                        Text("Loading Mumbai network…", color = DIM)
                    }
                    locked -> LockScreen { locked = false }
                    else -> Main(dao)
                }
            }
        }
    }
}

@Composable
fun LockScreen(onOk: () -> Unit) {
    val ctx = LocalContext.current
    val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    val l = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) onOk() }
    val go = {
        @Suppress("DEPRECATION")
        val i = km.createConfirmDeviceCredentialIntent("TR Live", "Unlock")
        if (i == null || !km.isDeviceSecure) onOk() else l.launch(i)
    }
    LaunchedEffect(Unit) { go() }
    Column(Modifier.fillMaxSize().padding(40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        TrainLogo(96.dp); Spacer(Modifier.height(20.dp)); GBtn("Unlock") { go() }
    }
}

@Composable
fun Main(d: TrDao) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(16.dp, 10.dp, 16.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) {
            TrainLogo(52.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("TR Live", fontSize = 24.sp, fontWeight = FontWeight.Black)
                Text("Mumbai Local & Metro • ${Router.all.size} stations", fontSize = 12.sp, color = DIM)
            }
            if (Live.running) LiveBadge()
        }
        Row(Modifier.padding(14.dp, 8.dp).fillMaxWidth().glass(99.dp).padding(5.dp)) {
            listOf(Mode.ADULT to "Adult", Mode.KIDS to "Kids", Mode.SENIOR to "Senior").forEach { (m, n) ->
                val on = UiState.mode == m; val s = RoundedCornerShape(99.dp)
                Box(
                    Modifier.weight(1f).jelly(s, if (on) Brush.verticalGradient(listOf(Color(0xFFFF6A78), RED, Color(0xFFB3162A))) else null) { UiState.mode = m; UiState.save() }.padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) { Text(n, fontWeight = FontWeight.Bold, color = if (on) Color.White else DIM) }
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> TrainsScreen(d) { tab = 1 }
                1 -> LiveScreen(d)
                2 -> MapScreen(d)
                3 -> MoreScreen(d)
                else -> SettingsScreen()
            }
        }
        val items: List<Triple<String, ImageVector, Int>> = listOf(
            Triple(T.s("trains"), Icons.Default.Home, 0),
            Triple(T.s("live"), Icons.Default.LocationOn, 1),
            Triple(T.s("map"), Icons.Default.Place, 2),
            Triple(T.s("more"), Icons.Default.Menu, 3),
            Triple(T.s("set"), Icons.Default.Settings, 4)
        )
        Row(Modifier.padding(14.dp, 6.dp, 14.dp, 14.dp).fillMaxWidth().glass(99.dp).padding(6.dp)) {
            items.forEach { (n, ic, i) ->
                val on = tab == i; val s = RoundedCornerShape(99.dp)
                Column(
                    Modifier.weight(1f).jelly(s, if (on) Brush.verticalGradient(listOf(Color(0x44FFFFFF), Color(0x22FFFFFF))) else null) { tab = i }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(ic, n, tint = if (on) Color.White else DIM, modifier = Modifier.size(22.dp))
                    Text(n, fontSize = 10.sp, color = if (on) Color.White else DIM, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun StationCard(label: String, value: String, code: String, dot: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().glass().clickable { onClick() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(dot))
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(label.uppercase(), fontSize = 11.sp, color = DIM)
            Text(value, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (code.isNotEmpty()) Tag(code, Color(0x33FFFFFF))
    }
}

@Composable
fun StationPicker(d: TrDao, filterLine: String? = null, onPick: (String) -> Unit, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val names = remember(filterLine) {
        val base = if (filterLine != null) Router.byLine(filterLine) else Router.all
        base.map { it.name }.distinct().let { if (filterLine != null) it else it.sorted() }
    }
    val list = names.filter { n ->
        q.isBlank() || n.contains(q, true) ||
            Router.code(n).contains(q, true) ||
            (Router.all.firstOrNull { it.name == n }?.mr?.contains(q) == true)
    }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xF0101010)).glass(28.dp).padding(14.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search station or code / शोधा") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            LazyColumn {
                items(list) { n ->
                    val cd = Router.code(n)
                    Row(Modifier.fillMaxWidth().clickable { onPick(n) }.padding(vertical = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Text(Router.disp(n), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            if (cd.isNotEmpty()) Text("  $cd", fontSize = 12.sp, color = DIM)
                        }
                        if (filterLine == null) Row {
                            Text("🏠", Modifier.clickable { scope.launch(Dispatchers.IO) { d.fav(Fav("home", n)) } }.padding(8.dp))
                            Text("💼", Modifier.clickable { scope.launch(Dispatchers.IO) { d.fav(Fav("work", n)) } }.padding(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DepRow(d: Dep, l: Leg, onTrack: () -> Unit) {
    val metro = Seed.isMetro(l.line)
    val w = (d.at - nowMin()).coerceAtLeast(0)
    val tag = if (metro) "Metro" else if (d.fast) "Fast" else "Slow"
    val tc = if (metro) Color(0xFF0E8A4F) else if (d.fast) RED else Color(0xFF555555)
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            when (UiState.mode) {
                Mode.ADULT -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(hm(d.at), fontWeight = FontWeight.Black, fontSize = 21.sp)
                        Text("  in $w min", color = GREEN, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Text("→ ${hm(d.arr)} • #${d.trainNo} • ${d.cars}-Car" + if (d.plat > 0) " • PF ${d.plat}" else "", color = DIM, fontSize = 12.sp)
                }
                Mode.KIDS -> {
                    Text("In $w min (${hm(d.at)})", fontWeight = FontWeight.Black, fontSize = 20.sp)
                    Text(if (d.fast) "Zoom train ⚡ #${d.trainNo}" else "Chill train 🐢 #${d.trainNo}", color = DIM, fontSize = 12.sp)
                }
                Mode.SENIOR -> {
                    Text("Train in $w minutes", fontWeight = FontWeight.Black, fontSize = 20.sp)
                    Text("Leaves ${hm(d.at)} • Reaches ${hm(d.arr)} • #${d.trainNo}", color = DIM, fontSize = 13.sp)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tag(tag, tc)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(99.dp)).background(Color(0x2A2FE08A)).clickable { onTrack() }.padding(horizontal = 10.dp, vertical = 6.dp)
            ) { Text("▶ Live", color = GREEN, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun TrainsScreen(d: TrDao, onGoLive: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var res by remember { mutableStateOf<List<TripRes>?>(null) }
    var pick by remember { mutableIntStateOf(0) }
    var filterFast by remember { mutableIntStateOf(0) } // 0=All, 1=Fast, 2=Slow
    var firstMode by remember { mutableStateOf(false) }
    var favs by remember { mutableStateOf<List<Fav>>(emptyList()) }
    LaunchedEffect(pick) { favs = withContext(Dispatchers.IO) { d.favs() } }
    val m = UiState.mode
    if (pick > 0) StationPicker(d, null, { if (pick == 1) Sel.from = it else Sel.to = it; res = null; pick = 0 }, { pick = 0 })

    fun search() {
        scope.launch {
            val legs = Router.find(Sel.from, Sel.to)
            val r = if (legs == null) emptyList() else trips(d, legs, filterFast, firstMode)
            res = r
            val f = r.firstOrNull()?.deps?.firstOrNull()
            if (f != null) {
                val wait = (f.at - nowMin()).coerceAtLeast(0)
                ctx.getSharedPreferences("w", 0).edit().putString("t", "${Sel.from} → ${Sel.to}\nNext ${hm(f.at)} • in $wait min").apply()
                TrWidget.push(ctx)
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp, 4.dp, 14.dp, 16.dp)) {
        if (favs.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            favs.forEach { f ->
                Chip((if (f.k == "home") "🏠 " else "💼 ") + Router.disp(f.label), false) {
                    if (f.k == "home") Sel.from = f.label else Sel.to = f.label
                    res = null
                }
            }
        }
        StationCard(T.s("from"), Router.disp(Sel.from), Router.code(Sel.from), GREEN) { pick = 1 }
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            Box(Modifier.offset(y = (-4).dp).size(46.dp).jelly(CircleShape, Brush.verticalGradient(listOf(Color.White, Color(0xFFBDBDBD)))) {
                val a = Sel.from; Sel.from = Sel.to; Sel.to = a; res = null
            }, Alignment.Center) { Text("⇅", color = Color.Black, fontSize = 20.sp) }
        }
        StationCard(T.s("to"), Router.disp(Sel.to), Router.code(Sel.to), RED) { pick = 2 }

        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp)) {
            Chip("All", filterFast == 0) { filterFast = 0; if (res != null) search() }
            Chip("Fast", filterFast == 1) { filterFast = 1; if (res != null) search() }
            Chip("Slow", filterFast == 2) { filterFast = 2; if (res != null) search() }
            Chip(if (firstMode) "First trains" else "Now", firstMode) { firstMode = !firstMode; if (res != null) search() }
        }

        GBtn(if (m == Mode.KIDS) "Show my trains! 🚆" else T.s("find"), mod = Modifier.padding(top = 12.dp)) { search() }

        res?.let { r ->
            Spacer(Modifier.height(14.dp))
            if (r.isEmpty() || r.all { it.deps.isEmpty() }) {
                GlassCard { Text("No trains found right now. Try 'First trains' or 'All' filter.") }
            } else r.forEachIndexed { i, t ->
                if (r.size > 1) Text("Leg ${i + 1} • ${t.leg.line}: ${Router.disp(t.leg.from.name)} → ${Router.disp(t.leg.to.name)}" + (if (i == 0) "  (change at ${Router.disp(t.leg.to.name)})" else ""), color = DIM, fontSize = 12.sp, modifier = Modifier.padding(4.dp))
                GlassCard {
                    t.deps.forEach { dep ->
                        DepRow(dep, t.leg) {
                            Live.legs = r.map { it.leg }
                            Live.legIdx = i
                            Live.line = t.leg.line
                            Live.fromName = t.leg.from.name
                            Live.destName = t.leg.to.name
                            Live.idx = t.leg.from.idx.toFloat()
                            Live.trainNo = dep.trainNo
                            Live.isFast = dep.fast
                            Live.cars = dep.cars
                            Live.schedDepMin = dep.at
                            Live.delayMin = 0
                            Live.cancelled = false
                            ContextCompat.startForegroundService(ctx, Intent(ctx, TrackService::class.java))
                            onGoLive()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KV(k: String, v: String, mod: Modifier = Modifier) {
    Column(mod.clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF)).padding(10.dp)) {
        Text(k, fontSize = 11.sp, color = DIM)
        Text(v, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
    }
}

@Composable
fun Train3D(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // Ground shadow and metallic lower chassis.
        drawOval(Color.Black.copy(.42f), Offset(w * .10f, h * .78f), Size(w * .82f, h * .13f))
        val body = Path().apply {
            moveTo(w * .12f, h * .42f); lineTo(w * .23f, h * .20f)
            cubicTo(w * .27f, h * .1333f, w * .3367f, h * .10f, w * .43f, h * .10f)
            lineTo(w * .78f, h * .10f); cubicTo(w * .8533f, h * .1133f, w * .89f, h * .2267f, w * .91f, h * .28f)
            lineTo(w * .91f, h * .70f); lineTo(w * .12f, h * .70f); close()
        }
        drawPath(body, Brush.verticalGradient(listOf(Color(0xFFF4F7FC), Color(0xFF9EAFC2), Color(0xFF46566A)), 0f, h))
        // Front face gives the train a forward-facing 3D silhouette.
        val nose = Path().apply {
            moveTo(w * .12f, h * .42f); lineTo(w * .23f, h * .20f)
            cubicTo(w * .27f, h * .1333f, w * .3367f, h * .10f, w * .43f, h * .10f)
            lineTo(w * .43f, h * .70f); lineTo(w * .12f, h * .70f); close()
        }
        drawPath(nose, Brush.horizontalGradient(listOf(Color(0xFFE8F0FA), Color(0xFF71849B)), w * .12f, w * .43f))
        drawPath(body, Color.White.copy(.55f), style = Stroke(width = w * .012f))
        // Panoramic dark windows with individual reflections.
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF17364D), Color(0xFF071522))), Offset(w * .29f, h * .22f), Size(w * .52f, h * .23f), CornerRadius(w * .045f))
        for (i in 0..3) {
            val x = w * (.34f + i * .115f)
            drawLine(Color(0xFF8DE4FF).copy(.55f), Offset(x, h * .25f), Offset(x + w * .035f, h * .40f), w * .012f)
        }
        drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFFFF4057), Color(0xFFB71935))), Offset(w * .13f, h * .55f), Size(w * .77f, h * .075f), CornerRadius(h * .025f))
        drawRoundRect(Color(0xFF26394B), Offset(w * .20f, h * .67f), Size(w * .70f, h * .09f), CornerRadius(h * .035f))
        drawCircle(Color(0xFFFFF2B0), w * .035f, Offset(w * .19f, h * .50f))
        drawCircle(Color(0xFFFFF2B0), w * .035f, Offset(w * .84f, h * .50f))
        for (i in 0..3) drawCircle(Color(0xFF172331), w * .055f, Offset(w * (.27f + i * .16f), h * .77f))
        drawLine(Color.White.copy(.8f), Offset(w * .26f, h * .15f), Offset(w * .75f, h * .15f), w * .012f, StrokeCap.Round)
    }
}

@Composable
fun TrainJourneyHero(stations: List<Station>, nextName: String) {
    val raw = if (stations.size > 1) (Live.idx / (stations.size - 1)).coerceIn(0f, 1f) else 0f
    val progress by animateFloatAsState(raw, spring(dampingRatio = .82f, stiffness = 90f), label = "train-route-progress")
    val source = when {
        !Live.running -> "TRACKING NOT STARTED"
        Live.cancelled -> "SERVICE CANCELLED"
        Live.towerKnown -> "CELL-TOWER POSITION ESTIMATE"
        Live.hasFix -> "GPS POSITION ESTIMATE"
        else -> "TIMETABLE-BASED ESTIMATE"
    }
    val sourceColor = when {
        Live.cancelled -> RED
        Live.towerKnown || Live.hasFix -> GREEN
        else -> AMBER
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).glass(30.dp).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("YOUR JOURNEY", color = DIM, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                Text("${Router.disp(Live.fromName)}  →  ${Router.disp(Live.destName)}", fontSize = 18.sp, fontWeight = FontWeight.Black)
            }
            Box(Modifier.clip(RoundedCornerShape(99.dp)).background(sourceColor.copy(.14f)).border(1.dp, sourceColor.copy(.65f), RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(if (Live.cancelled) "STOP" else if (Live.delayMin > 0) "DELAY +${Live.delayMin}m" else if (Live.running && (Live.towerKnown || Live.hasFix)) "ESTIMATED" else "STANDBY", color = sourceColor, fontSize = 10.sp, fontWeight = FontWeight.Black)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(142.dp).padding(top = 8.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height * .76f
                drawLine(Color.White.copy(.12f), Offset(8f, y), Offset(size.width - 8f, y), 18f, StrokeCap.Round)
                drawLine(Color(0xFF263B4A), Offset(8f, y), Offset(size.width - 8f, y), 8f, StrokeCap.Round)
                drawLine(Brush.horizontalGradient(listOf(GREEN.copy(.9f), Color(0xFF66D9FF))), Offset(8f, y), Offset(8f + (size.width - 16f) * progress, y), 5f, StrokeCap.Round)
                for (i in 0..8) {
                    val x = 8f + (size.width - 16f) * i / 8f
                    drawCircle(if (i / 8f <= progress) GREEN else Color.White.copy(.35f), 5f, Offset(x, y))
                }
            }
            val trainWidth = 116.dp
            Box(Modifier.offset(x = ((maxWidth - trainWidth) * progress).coerceIn(0.dp, maxWidth - trainWidth), y = 2.dp).width(trainWidth).height(112.dp)) {
                Train3D(Modifier.fillMaxSize())
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("START", color = DIM, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text(Router.disp(Live.fromName), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("DESTINATION", color = DIM, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text(Router.disp(Live.destName), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(.055f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(sourceColor))
            Column(Modifier.padding(start = 9.dp).weight(1f)) {
                Text("${T.s("next")}: ${Router.disp(nextName)}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Text(source, color = sourceColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp)
            }
            Text("${Live.eta()} min", fontSize = 17.sp, fontWeight = FontWeight.Black)
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KV("SPEED", if (Live.hasFix || Live.towerKnown) "${Live.speedKmh} km/h" else "—", Modifier.weight(1f))
            KV("ETA", "${Live.eta()} min", Modifier.weight(1f))
            KV("STOPS", "${Live.stopsLeft()}", Modifier.weight(1f))
        }
        Text("Position is an estimate from device GPS / learned cell towers or timetable. No verified railway live-feed connection is configured.", color = DIM, fontSize = 10.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
fun LiveScreen(d: TrDao) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun has(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    var ok by remember { mutableStateOf(has(Manifest.permission.ACCESS_FINE_LOCATION) && has(Manifest.permission.READ_PHONE_STATE)) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        ok = has(Manifest.permission.ACCESS_FINE_LOCATION) && has(Manifest.permission.READ_PHONE_STATE)
    }
    val bg = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var checkInOpen by remember { mutableStateOf(false) }
    var checkInMsg by remember { mutableStateOf("") }

    val st = Router.byLine(Live.line)
    val nx = Live.next()
    val c = Live.cell

    if (checkInOpen) {
        StationPicker(d, Live.line, { stationName ->
            checkInOpen = false
            val target = st.firstOrNull { it.name == stationName }
            if (target != null) {
                Live.idx = target.idx.toFloat()
                Live.lastLat = target.lat
                Live.lastLng = target.lng
                Live.hasFix = true
                scope.launch(Dispatchers.IO) {
                    val cells = Live.visibleCells.ifEmpty { CellReader.readAll(ctx) }
                    for (cell in cells.take(4)) {
                        d.tower(Tower(cell.cid, cell.tac, target.lat, target.lng, 5, target.name))
                    }
                    Live.learned = d.towerCount()
                }
                checkInMsg = "Bound ${Live.visibleCells.size.coerceAtLeast(1)} cell tower(s) to ${target.name}"
            }
        }, { checkInOpen = false })
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp, 4.dp, 14.dp, 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(Live.serviceTitle(), fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text("${Live.line} • ${Live.cars}-Car", fontSize = 12.sp, color = DIM)
            }
            when {
                Live.cancelled -> Tag("CANCELLED", RED)
                Live.delayMin > 0 -> Tag("+${Live.delayMin}m LATE", AMBER)
                Live.running -> LiveBadge()
            }
        }

        if (!ok) GlassCard {
            Text("TR Live uses Android AllCellInfo (no API key or internet needed) to track your train offline, and learns GPS ↔ tower pairs. Allow Location and Phone state.")
            GBtn("Allow location & phone", mod = Modifier.padding(top = 10.dp)) {
                val l = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.READ_PHONE_STATE)
                if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
                perm.launch(l.toTypedArray())
            }
        } else if (Build.VERSION.SDK_INT >= 29 && !has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) GlassCard {
            Text("For tracking with the screen off, choose “Allow all the time”.")
            GBtn("Allow location all the time", true, Modifier.padding(top = 10.dp)) { bg.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
        }

        Text("${Router.disp(Sel.from)} → ${Router.disp(Sel.to)}", color = DIM, modifier = Modifier.padding(4.dp))
        GBtn(if (Live.running) T.s("stop") else T.s("start"), green = Live.running, mod = Modifier.padding(bottom = 12.dp)) {
            if (Live.running) {
                ctx.startService(Intent(ctx, TrackService::class.java).setAction("STOP"))
            } else {
                val legs = Router.find(Sel.from, Sel.to)
                if (legs != null) {
                    Live.legs = legs
                    Live.legIdx = 0
                    Live.line = legs[0].line
                    Live.fromName = legs[0].from.name
                    Live.destName = legs[0].to.name
                    Live.idx = legs[0].from.idx.toFloat()
                    Live.delayMin = 0
                    Live.cancelled = false
                    ContextCompat.startForegroundService(ctx, Intent(ctx, TrackService::class.java))
                }
            }
        }

        if (Live.alarmActive) {
            GBtn("🔔 Dismiss Destination Alarm", mod = Modifier.padding(bottom = 10.dp)) {
                ctx.startService(Intent(ctx, TrackService::class.java).setAction("DISMISS_ALARM"))
            }
        }

        TrainJourneyHero(st, nx?.name ?: "—")

        if (Live.legs.size > 1 && Live.legIdx + 1 < Live.legs.size) {
            val nextLeg = Live.legs[Live.legIdx + 1]
            GBtn("Switch to Leg ${Live.legIdx + 2}: ${nextLeg.line} (${nextLeg.from.name})", true, Modifier.padding(bottom = 10.dp)) {
                Live.legIdx += 1
                Live.line = nextLeg.line
                Live.fromName = nextLeg.from.name
                Live.destName = nextLeg.to.name
                Live.idx = nextLeg.from.idx.toFloat()
            }
        }

        GlassCard {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("AllCellInfo (Offline Tower)", fontWeight = FontWeight.Bold)
                Text("${Live.visibleCells.size} visible", fontSize = 12.sp, color = GREEN)
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KV("Cell ID", c?.cid?.toString() ?: "—", Modifier.weight(1f))
                KV("Signal", c?.let { "${it.dbm} dBm ${it.type}" } ?: "—", Modifier.weight(1f))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KV("MCC-MNC", c?.let { "${it.mcc}-${it.mnc}" } ?: "—", Modifier.weight(1f))
                KV("TAC / LAC", c?.tac?.toString() ?: "—", Modifier.weight(1f))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KV("Matched", "${Live.matchedTowers} tower(s)", Modifier.weight(1f))
                KV("Learned DB", "${Live.learned}", Modifier.weight(1f))
            }
            GBtn("📍 Check-in at station (learn tower now)", true, Modifier.padding(top = 10.dp)) { checkInOpen = true }
            if (checkInMsg.isNotEmpty()) Text(checkInMsg, color = GREEN, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }

        GlassCard {
            Text("Manual alert preview • not railway data", fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp)) {
                Chip("On Time", Live.delayMin == 0 && !Live.cancelled) { Live.delayMin = 0; Live.cancelled = false }
                Chip("+5 min", false) { Live.delayMin += 5 }
                Chip("+15 min", false) { Live.delayMin += 15 }
                Chip(if (Live.cancelled) "Restore" else "Cancelled", Live.cancelled) { Live.cancelled = !Live.cancelled }
            }
        }

        if (UiState.women) GBtn("SOS • Call 112") { dial(ctx, "112") }
    }
}

@Composable
fun MapScreen(d: TrDao) {
    val line = if (Live.running) Live.line else (Router.find(Sel.from, Sel.to)?.firstOrNull()?.line ?: "Western")
    val st = Router.byLine(line)
    val towers = remember { mutableStateListOf<Tower>() }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var tilt3d by remember { mutableStateOf(true) }
    var selectedStation by remember { mutableStateOf<Station?>(null) }

    LaunchedEffect(Live.learned) {
        val t = withContext(Dispatchers.IO) { d.towers() }
        towers.clear()
        towers.addAll(t)
    }
    if (st.size < 2) return

    Column(Modifier.fillMaxSize().padding(14.dp, 4.dp, 14.dp, 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("$line • 3D glass map", fontWeight = FontWeight.Black, fontSize = 18.sp)
            Row {
                Chip(if (tilt3d) "3D" else "2D", tilt3d) { tilt3d = !tilt3d }
                Chip("Reset", false) { zoom = 1f; pan = Offset.Zero }
            }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().glass(30.dp).pointerInput(Unit) {
                detectTransformGestures { _, panChange, zoomChange, _ ->
                    zoom = (zoom * zoomChange).coerceIn(0.8f, 4f)
                    pan += panChange
                }
            }
        ) {
            Canvas(
                Modifier.fillMaxSize().padding(24.dp).graphicsLayer {
                    rotationX = if (tilt3d) 40f else 0f
                    cameraDistance = 16f * density
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                }
            ) {
                val minLa = st.minOf { it.lat }; val maxLa = st.maxOf { it.lat }
                val minLn = st.minOf { it.lng }; val maxLn = st.maxOf { it.lng }
                fun pt(la: Double, ln: Double) = Offset(
                    ((ln - minLn) / (maxLn - minLn + 1e-9) * size.width * .88 + size.width * .06).toFloat(),
                    ((maxLa - la) / (maxLa - minLa + 1e-9) * size.height * .88 + size.height * .06).toFloat()
                )
                for (i in 0..5) for (j in 0..7) {
                    drawRoundRect(
                        Color.White.copy(.05f + ((i + j) % 3) * .025f),
                        Offset(i * size.width / 6 + 4f, j * size.height / 8 + 4f),
                        Size(size.width / 6 - 8f, size.height / 8 - 8f),
                        CornerRadius(18f)
                    )
                }
                val path = Path()
                st.forEachIndexed { i, s -> val p = pt(s.lat, s.lng); if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
                drawPath(path, Color.Black.copy(.5f), style = Stroke(24f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, Brush.linearGradient(listOf(GREEN, RED), Offset.Zero, Offset(size.width, size.height)), style = Stroke(10f, cap = StrokeCap.Round, join = StrokeJoin.Round))

                towers.filter { it.lat in minLa - .02..maxLa + .02 && it.lng in minLn - .02..maxLn + .02 }.forEach {
                    val p = pt(it.lat, it.lng)
                    drawCircle(GREEN.copy(.22f), 28f, p)
                    drawCircle(GREEN, 7f, p)
                }
                st.forEach {
                    val p = pt(it.lat, it.lng)
                    if (it.hub) drawCircle(Color.White.copy(.35f), 14f, p)
                    drawCircle(if (selectedStation?.id == it.id) AMBER else Color.White, 7f, p)
                }

                val f = Live.idx.coerceIn(0f, (st.size - 1).toFloat())
                val i0 = floor(f).toInt().coerceAtMost(st.size - 2)
                val t = f - i0
                val a = pt(st[i0].lat, st[i0].lng)
                val b = pt(st[i0 + 1].lat, st[i0 + 1].lng)
                val m = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
                drawCircle(RED.copy(.3f), 32f, m)
                drawCircle(Color.White, 16f, m)
                drawCircle(RED, 10f, m)
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp)) {
            st.forEach { s ->
                Chip("${s.code} • ${s.name}", selectedStation?.id == s.id) { selectedStation = s }
            }
        }
        selectedStation?.let { s ->
            GlassCard(Modifier.padding(top = 6.dp)) {
                Text("${Router.disp(s.name)} (${s.code})", fontWeight = FontWeight.ExtraBold)
                Text("${s.cumKm} km • ${s.cumMin} min from terminus • ${s.plats} platforms", color = DIM, fontSize = 12.sp)
            }
        } ?: Text("Pinch/drag to zoom • Green = learned towers • Red marker = estimated train position", color = DIM, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

fun dial(c: Context, n: String) { c.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$n")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
fun openStore(c: Context, q: String) {
    try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?c=apps&q=" + Uri.encode(q))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: Exception) { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?c=apps&q=" + Uri.encode(q))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
fun shareText(c: Context, t: String) {
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
@android.annotation.SuppressLint("MissingPermission")
fun lastPos(c: Context): Pair<Double, Double>? {
    if (Live.hasFix) return Live.lastLat to Live.lastLng
    return try {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        l?.let { it.latitude to it.longitude }
    } catch (_: Exception) { null }
}

@Composable
fun Sec(t: String, content: @Composable ColumnScope.() -> Unit) {
    Text(t.uppercase(), fontSize = 12.sp, color = DIM, modifier = Modifier.padding(4.dp, 8.dp, 4.dp, 6.dp))
    GlassCard(content = content)
}

@Composable
fun MoreScreen(d: TrDao) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf("") }
    val pickCsv = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val t = try { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Exception) { "" }
            msg = importTimetableCsv(d, t)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp, 4.dp, 14.dp, 16.dp)) {
        Sec("Fare estimate") {
            val legs = Router.find(Sel.from, Sel.to)
            if (legs == null) Text("Pick two different stations on the Trains tab.") else {
                val (lk, mk) = Router.km(legs)
                Text("${Router.disp(Sel.from)} → ${Router.disp(Sel.to)}", fontWeight = FontWeight.Bold)
                if (lk > 0) { val f2 = Router.localFare(lk); Text("Local ${"%.1f".format(lk)} km • 2nd class ≈ ₹$f2 • 1st class ≈ ₹${f2 * 6}") }
                if (mk > 0) Text("Metro ${"%.1f".format(mk)} km • ≈ ₹${Router.metroFare(mk)}")
                Text("Estimate only. Check the official fare chart.", color = DIM, fontSize = 12.sp)
            }
        }
        Sec("Safety") {
            GBtn("Call 139 • Railway helpline") { dial(ctx, "139") }
            GBtn("Call 100 • Police", mod = Modifier.padding(top = 8.dp)) { dial(ctx, "100") }
            GBtn("Call 112 • Emergency", mod = Modifier.padding(top = 8.dp)) { dial(ctx, "112") }
            GBtn("Share my live location", true, Modifier.padding(top = 8.dp)) {
                val p = lastPos(ctx)
                if (p == null) msg = "No location yet. Start Live tracking first." else shareText(ctx, "I'm on ${Live.serviceTitle()} to ${Router.disp(Sel.to)}. My location: https://maps.google.com/?q=${p.first},${p.second}")
            }
            Text("Lost & found: contact the station master or call 139.", color = DIM, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Sec("Tickets") {
            GBtn("UTS • local train tickets") { openStore(ctx, "UTS railway ticket") }
            GBtn("Metro tickets", true, Modifier.padding(top = 8.dp)) { openStore(ctx, "Mumbai metro ticket") }
        }
        Sec("Import official timetable (CSV)") {
            Text("Rows: line,dir,HH:MM,fast,plat,cars,trainNo", color = DIM, fontSize = 12.sp)
            GBtn("Choose CSV file", true, Modifier.padding(top = 8.dp)) { pickCsv.launch("*/*") }
        }
        Sec("Offline timetable (Room DB)") {
            Text("${Router.all.size} stations • full Mumbai Local & Metro timetable")
            GBtn("Reload bundled stations & timetable", mod = Modifier.padding(top = 8.dp)) {
                scope.launch(Dispatchers.IO) {
                    d.clearDeps(); d.clearStations()
                    Seed.run(AppDb.get(ctx), ctx)
                    Router.all = d.allStations()
                }
                msg = "Reloaded full Mumbai network & timetable."
            }
        }
        Sec("Backup favourites") {
            GBtn("Export") { scope.launch { val f = withContext(Dispatchers.IO) { d.favs() }; shareText(ctx, f.joinToString("\n") { "${it.k}=${it.label}" }) } }
            GBtn("Import from clipboard", true, Modifier.padding(top = 8.dp)) {
                val t = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                scope.launch(Dispatchers.IO) { t.lines().forEach { l -> val p = l.split("="); if (p.size == 2 && (p[0] == "home" || p[0] == "work")) d.fav(Fav(p[0], p[1].trim())) } }
                msg = "Imported."
            }
        }
        if (msg.isNotEmpty()) Text(msg, color = GREEN, modifier = Modifier.padding(8.dp))
    }
}

@Composable
fun SwRow(t: String, sub: String, v: Boolean, on: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(t, fontWeight = FontWeight.SemiBold); Text(sub, fontSize = 12.sp, color = DIM) }
        Switch(v, { on(it); UiState.save() }, colors = SwitchDefaults.colors(checkedTrackColor = GREEN, checkedThumbColor = Color.White))
    }
}

@Composable
fun SettingsScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp, 4.dp, 14.dp, 16.dp)) {
        Sec("Language") {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Chip("English", UiState.lang == Lang.EN) { UiState.lang = Lang.EN; UiState.save() }
                Chip("मराठी", UiState.lang == Lang.MR) { UiState.lang = Lang.MR; UiState.save() }
                Chip("हिन्दी", UiState.lang == Lang.HI) { UiState.lang = Lang.HI; UiState.save() }
            }
        }
        Sec("Look") {
            Text("Glass frost"); Slider(UiState.frost, { UiState.frost = it; UiState.save() }, valueRange = 0.02f..0.3f, colors = SliderDefaults.colors(thumbColor = RED, activeTrackColor = RED))
            Text("Text size"); Slider(UiState.textScale, { UiState.textScale = it; UiState.save() }, valueRange = 0.85f..1.6f, colors = SliderDefaults.colors(thumbColor = RED, activeTrackColor = RED))
            SwRow("Glass blur", "Soft frosted glass surface", UiState.blur) { UiState.blur = it }
            SwRow("High contrast", "Stronger glass for easier reading", UiState.contrast) { UiState.contrast = it }
            SwRow("Haptic jelly taps", "Soft vibration on taps", UiState.haptics) { UiState.haptics = it }
        }
        Sec("Tracking & safety") {
            SwRow("Destination alarm", "Wake me ${UiState.alarmStops} stations before", UiState.alarm) { UiState.alarm = it }
            Row(Modifier.padding(bottom = 8.dp)) {
                listOf(1, 2, 3).forEach { n ->
                    Chip("$n stop${if (n > 1) "s" else ""} early", UiState.alarmStops == n) { UiState.alarmStops = n; UiState.save() }
                }
            }
            SwRow("Voice read-out", "Speak the next station", UiState.voice) { UiState.voice = it }
            SwRow("Battery saver", "Check tower every 15 s", UiState.saver) { UiState.saver = it }
            SwRow("Women's safety mode", "Big SOS button on Live screen", UiState.women) { UiState.women = it }
            SwRow("App lock", "Ask for phone PIN/fingerprint on open", UiState.lock) { UiState.lock = it }
        }
        Sec("Widget") { Text("Long-press the home screen → Widgets → TR Live to add the next-train widget.", color = DIM) }
    }
}
