from pathlib import Path

root = Path(__file__).resolve().parents[1] / "extracted" / "TRLive"
ui = root / "app/src/main/java/com/trlive/app/Ui.kt"
screens = root / "app/src/main/java/com/trlive/app/Screens.kt"
live = root / "app/src/main/java/com/trlive/app/Live.kt"
gradle = root / "app/build.gradle.kts"

def replace(path, old, new):
    text = path.read_text()
    if old not in text:
        raise SystemExit(f"Expected source block not found in {path}")
    path.write_text(text.replace(old, new, 1))

replace(ui,
"""val RED = Color(0xFFFF3B4E)
val GREEN = Color(0xFF2FE08A)
val AMBER = Color(0xFFFFB020)
val DIM = Color(0x99FFFFFF)""",
"""val RED = Color(0xFFFF5B78)
val GREEN = Color(0xFF62E6C2)
val AMBER = Color(0xFFFFC46B)
val DIM = Color(0xFF9DAABD)
val INK = Color(0xFF080D18)
val GLASS_EDGE = Color(0x40DDEBFF)""")

replace(ui,
"""fun Modifier.backdrop(): Modifier = this.background(Color(0xFF060606)).drawBehind {
    drawRect(Brush.radialGradient(listOf(Color(0x66FF3B4E), Color.Transparent), Offset(0f, 0f), size.width * .9f))
    drawRect(Brush.radialGradient(listOf(Color(0x552FE08A), Color.Transparent), Offset(size.width, size.height * .9f), size.width * .8f))
    drawRect(Brush.radialGradient(listOf(Color(0x33AAAAAA), Color.Transparent), Offset(size.width * .4f, size.height * .5f), size.width * .6f))
    val w = size.width / 6
    for (i in 0..5) for (j in 0..13) {
        drawRoundRect(Color.White.copy(.025f), Offset(i * w + 3f, j * w + 3f), Size(w - 6f, w - 6f), CornerRadius(16f))
    }
}""",
"""fun Modifier.backdrop(): Modifier = this
    .background(INK)
    .drawBehind {
        // Static GPU gradients avoid expensive per-frame blur.
        drawRect(Brush.radialGradient(listOf(Color(0x443F65C8), Color.Transparent), Offset(size.width * .08f, size.height * .05f), size.maxDimension * .78f))
        drawRect(Brush.radialGradient(listOf(Color(0x3328BFAE), Color.Transparent), Offset(size.width * .95f, size.height * .42f), size.maxDimension * .68f))
        drawRect(Brush.radialGradient(listOf(Color(0x22A45BCE), Color.Transparent), Offset(size.width * .45f, size.height), size.maxDimension * .72f))
    }""")

replace(ui,
"""    val a = UiState.frost + (if (UiState.contrast) .18f else 0f) + (if (UiState.blur) .03f else 0f)
    val s = RoundedCornerShape(r)
    return this.clip(s)
        .background(Brush.linearGradient(listOf(Color.White.copy((a + .12f).coerceAtMost(0.55f)), Color.White.copy(a.coerceAtMost(0.45f)))))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.6f), Color.White.copy(.08f))), s)""",
"""    val a = (UiState.frost + if (UiState.contrast) .16f else 0f).coerceIn(.04f, .34f)
    val shape = RoundedCornerShape(r)
    return this.clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xFF243149).copy(alpha = .42f + a), Color(0xFF111B2B).copy(alpha = .76f))))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.30f), GLASS_EDGE.copy(.08f), Color.White.copy(.12f))), shape)""")

replace(ui,
"""if (green) listOf(Color(0xFF7DFFC0), GREEN, Color(0xFF10985A))
        else listOf(Color(0xFFFF6A78), RED, Color(0xFFA8101F))""",
"""if (green) listOf(Color(0xFFB1FFF0), GREEN, Color(0xFF239C91))
        else listOf(Color(0xFF9BB8FF), Color(0xFF627FEA), Color(0xFF394DAA))""")

replace(ui,
"""val b = if (on) Brush.verticalGradient(listOf(Color.White, Color(0xFFBDBDBD)))
    else Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x1AFFFFFF)))""",
"""val b = if (on) Brush.verticalGradient(listOf(Color(0xFFB7C9FF), Color(0xFF718BEF)))
    else Brush.verticalGradient(listOf(Color(0x33DDEBFF), Color(0x12DDEBFF)))""")
replace(ui, "Text(t, color = if (on) Color.Black else Color.White, fontWeight = FontWeight.SemiBold)",
            "Text(t, color = Color.White, fontWeight = FontWeight.SemiBold)")

replace(screens,
"""Row(Modifier.padding(16.dp, 10.dp, 16.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) {
            TrainLogo(52.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("TR Live", fontSize = 24.sp, fontWeight = FontWeight.Black)
                Text("Mumbai Local & Metro • ${Router.all.size} stations", fontSize = 12.sp, color = DIM)
            }
            if (Live.running) LiveBadge()
        }""",
"""Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).glass(17.dp).padding(7.dp), contentAlignment = Alignment.Center) { TrainLogo(34.dp) }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("TR LIVE", fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
                Text("MUMBAI TRANSIT  •  ${Router.all.size} STATIONS", fontSize = 9.sp, color = DIM, letterSpacing = .8.sp)
            }
            if (Live.running) LiveBadge() else Text("MUMBAI", color = Color(0xFFB8C8F5), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.glass(99.dp).padding(horizontal = 12.dp, vertical = 8.dp))
        }""")

replace(screens,
"""Row(Modifier.padding(14.dp, 6.dp, 14.dp, 14.dp).fillMaxWidth().glass(99.dp).padding(6.dp)) {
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
        }""",
"""Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 5.dp, bottom = 12.dp).fillMaxWidth().glass(28.dp).padding(6.dp)) {
            items.forEach { (n, ic, i) ->
                val on = tab == i
                val shape = RoundedCornerShape(21.dp)
                Column(
                    Modifier.weight(1f).jelly(shape, if (on) Brush.verticalGradient(listOf(Color(0xFF526FAF).copy(.72f), Color(0xFF263B68).copy(.82f))) else null) { tab = i }.padding(vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(ic, n, tint = if (on) Color(0xFFC7D7FF) else DIM, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.height(3.dp))
                    Text(n.uppercase(), fontSize = 8.sp, color = if (on) Color.White else DIM, fontWeight = FontWeight.ExtraBold, letterSpacing = .45.sp)
                    if (on) Box(Modifier.padding(top = 4.dp).width(14.dp).height(2.dp).clip(CircleShape).background(Color(0xFFB8C9FF)))
                }
            }
        }""")

replace(screens,
"TR Live uses Android AllCellInfo (no API key or internet needed) to track your train offline, and learns GPS ↔ tower pairs. Allow Location and Phone state.",
"TR Live uses your phone GPS and Android cell information to estimate your position. GPS follows the phone, not the train; tower estimates are approximate and improve only after route learning. No live railway feed is connected.")
replace(screens,
"""Text(Live.status, fontWeight = FontWeight.Bold, color = if (Live.cancelled) RED else Color.White)
            BoxWithConstraints""",
"""Text(Live.status, fontWeight = FontWeight.Bold, color = if (Live.cancelled) RED else Color.White)
            Text("GPS measures this phone's movement, not a verified train position. Tower matching is approximate; timetable projection is not live tracking.", fontSize = 11.sp, color = DIM, modifier = Modifier.padding(top = 5.dp))
            BoxWithConstraints""")
replace(screens, 'Text("AllCellInfo (Offline Tower)", fontWeight = FontWeight.Bold)',
                    'Text("CELL NETWORK OBSERVATIONS", fontWeight = FontWeight.Bold)')

replace(live,
"""        var prevFixAt = 0L
        var prevLat = 0.0
        var prevLng = 0.0
        var fastCount = 0
        var lastCid = -1L
        var lastNext = ""
        var tick = 0
        val changes = ArrayDeque<Long>()""",
"""        var gpsMovingCount = 0
        var lastNext = ""
        var tick = 0""")
replace(live, '                prevFixAt = now; prevLat = loc.latitude; prevLng = loc.longitude\n', '')
replace(live, 'Live.status = "GPS active • learning ${cells.size} towers"\n                if (cells.isNotEmpty() && loc.accuracy < 80f) {',
"""Live.status = "Phone GPS active • learning ${cells.size} towers (≤45 m accuracy)"
                if (cells.isNotEmpty() && loc.accuracy <= 45f) {""")
replace(live,
"""                    if (prevFixAt > 0L && now - prevFixAt > 4000L) {
                        val dKm = Router.hav(prevLat, prevLng, estLat, estLng)
                        val dtHr = (now - prevFixAt) / 3600000.0
                        val spd = if (dtHr > 0) (dKm / dtHr).roundToInt().coerceIn(0, 110) else 0
                        if (spd > 2) Live.speedKmh = spd
                    }
""", "")
replace(live, '                    prevFixAt = now; prevLat = estLat; prevLng = estLng\n', '')
replace(live, 'Live.status = "AllCellInfo offline (${matched.size}/${cells.size} towers)"',
              'Live.status = "Approximate tower estimate (${matched.size}/${cells.size} learned cells)"')
replace(live, 'Live.status = "Offline timetable estimate"', 'Live.status = "No current fix • timetable projection only"')
replace(live,
"""            if (Live.speedKmh > 28) fastCount++ else fastCount = 0
            if (cell != null && cell.cid != lastCid) { lastCid = cell.cid; changes.addLast(now) }
            while (changes.isNotEmpty() && now - changes.first() > 120000L) changes.removeFirst()
            Live.onTrain = fastCount >= 2 || changes.size >= 3""",
"""            // Cell handovers alone do not prove that the user is aboard a train.
            // Only sustained GPS-measured movement is exposed as a movement hint.
            if (freshGps && Live.speedKmh >= 18) gpsMovingCount++ else gpsMovingCount = 0
            Live.onTrain = gpsMovingCount >= 3""")

replace(gradle, 'versionCode = 1\n        versionName = "1.0"', 'versionCode = 2\n        versionName = "1.1"')
print("TR Live source updates applied.")
