package ai.victorious.filemanager.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*

internal data class FlowStep(val code: String, val exits: Map<String, Int>)

internal fun methodFlow(source: String): List<FlowStep> {
    require(source.length <= 250000) { "Method too large for chart" }
    val labels = mutableMapOf<String, Int>()
    val code = mutableListOf<String>()
    val tables = mutableMapOf<String, Map<Int, String>>()
    val handlers = mutableListOf<List<String>>()
    val catchPattern = Regex("""\.catch(?:all)?\s*(\S*?)\s*\{\s*(:\S+)\s+\.\.\s+(:[^\s}]+)\s*}\s*(:\S+)""")
    var pending = ""
    var payload = ""
    var key = 0
    var cases = linkedMapOf<Int, String>()
    var annotationDepth = 0
    for (raw in source.lineSequence()) {
        val line = raw.trim()
        if (line.startsWith(".annotation ")) annotationDepth++
        if (annotationDepth > 0) {
            if (line.startsWith(".end annotation")) annotationDepth--
            continue
        }
        val token = line.substringBefore('#').trim()
        if (token.isEmpty()) continue
        if (payload.isNotEmpty()) {
            if (token == ".end $payload") {
                if (payload != "array-data") tables[pending] = cases
                payload = ""
                pending = ""
            } else if (payload != "array-data") {
                if (payload == "sparse-switch") key = Integer.decode(token.substringBefore("->").trim())
                val dest = token.substringAfter("->").trim()
                require(dest.startsWith(":") && cases.size < 512 && cases.put(key++, dest) == null) {
                    "Invalid or oversized switch"
                }
            }
            continue
        }
        when {
            token.startsWith(".catch") -> {
                val match = catchPattern.matchEntire(token) ?: error("Invalid catch directive")
                handlers.add(match.groupValues)
            }
            token.startsWith(".packed-switch") || token.startsWith(".sparse-switch") ||
                token.startsWith(".array-data") -> {
                payload = token.drop(1).takeWhile { !it.isWhitespace() }
                require(labels.remove(pending) == code.size) { "Missing payload label" }
                cases = linkedMapOf()
                if (payload == "packed-switch") key = Integer.decode(token.drop(14).trim())
            }
            token.startsWith(":") -> {
                pending = token
                labels[pending] = code.size
            }
            line.isBlank() || line.startsWith(".") || line.startsWith("#") -> continue
            else -> code.add(line)
        }
    }
    require(code.isNotEmpty() && source.contains(".method ")) { "No method body" }
    require(payload.isEmpty()) { "Unterminated data block" }
    val catches = mutableMapOf<Int, MutableMap<String, Int>>()
    var budget = 20000
    for ((_, type, from, untilLabel, handler) in handlers) {
        val start = labels.getValue(from)
        val end = labels.getValue(untilLabel)
        val dest = labels.getValue(handler)
        require(start < end && dest in code.indices)
        budget -= end - start
        require(budget >= 0) { "Too many handler links" }
        for (index in start until end)
            catches.getOrPut(index) { linkedMapOf() }["Catch " + type.ifEmpty { "all" }] = dest
    }
    return code.mapIndexed { i, line ->
        val op = line.substringBefore(' ')
        val exits = linkedMapOf<String, Int>()
        val conditional = op.startsWith("if-")
        val jump = op.startsWith("goto")
        val switch = op == "packed-switch" || op == "sparse-switch"
        if (switch) {
            val table = tables.getValue(line.substringBefore('#').substringAfterLast(',').trim())
            budget -= table.size
            require(budget >= 0 && i < code.lastIndex) { "Invalid or oversized switch graph" }
            for ((value, label) in table) {
                val dest = labels.getValue(label)
                require(dest in code.indices)
                exits["Case $value"] = dest
            }
        }
        if (conditional || jump) {
            val target = labels[line.substringBefore('#').trim().substringAfterLast(' ')]
            require(target != null && target in code.indices) { "Unresolved branch at instruction ${i+1}" }
            exits[if (jump) "Jump" else "True"] = target
        }
        if (!jump && !op.startsWith("return") && op != "throw" && i < code.lastIndex)
            exits[if (conditional) "False" else if (switch) "Default" else "Next"] = i + 1
        catches[i]?.let { exits.putAll(it) }
        FlowStep(line, exits)
    }
}

@Composable
internal fun MethodChart(source: String) {
    val result = remember(source) { runCatching { methodFlow(source) } }
    val steps = result.getOrElse { Text(it.message ?: "Unavailable"); return }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var graph by remember(source) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 12.dp)) {
        var guide by remember { mutableStateOf(false) }
        if (guide) InstructionGuide("") { guide = false }
        Row {
            TextButton({ guide = true }) { Text("Instructions") }
            TextButton(onClick = { graph = !graph }) { Text(if (graph) "Show list" else "Show graph") }
        }
        if (graph) {
            FlowGraph(steps)
            return@Column
        }
        Text("Catch links show protected ranges · tap a target to jump", style = MaterialTheme.typography.labelMedium)
        LazyColumn(state = state) {
            itemsIndexed(steps) { i, step ->
                OutlinedCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text("${i+1}   ${step.code}", Modifier.padding(10.dp))
                    Column {
                        if (step.exits.isEmpty()) Text("End", Modifier.padding(10.dp))
                        step.exits.forEach { (label, dest) ->
                            TextButton(onClick = { scope.launch { state.scrollToItem(dest) } }) {
                                val color = MaterialTheme.colorScheme.primary
                                androidx.compose.foundation.Canvas(Modifier.size(28.dp, 20.dp)) {
                                    val tip = androidx.compose.ui.geometry.Offset(size.width * .75f, size.height * .6f)
                                    val start = androidx.compose.ui.geometry.Offset(2.dp.toPx(), 0f)
                                    drawLine(color, start, start.copy(y = tip.y), 2.dp.toPx())
                                    drawLine(color, start.copy(y = tip.y), tip, 2.dp.toPx())
                                    for (dy in listOf(-4f, 4f))
                                        drawLine(color, tip, tip.copy(x = tip.x - 5.dp.toPx(), y = tip.y + dy.dp.toPx()), 2.dp.toPx())
                                }
                                Text("$label → ${dest+1}")
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun parseMarks(value: String, size: Int): List<IntRange> {
    var last = -2
    return value.split(',').map {
        val pair = it.trim().split('-')
        require(pair.size == 2)
        val start = pair.first().toInt()
        val end = pair.last().toInt()
        require(start > last + 1 && end in start until size)
        last = end
        start..end
    }
}

/** Inverse pixel map. Fixed runs keep their width. Stretch runs share extra pixels proportionally. */
internal fun previewAxis(size: Int, ranges: List<IntRange>, extra: Int, limit: Int): IntArray {
    val stretch = BooleanArray(size)
    for (range in ranges) for (i in range) stretch[i] = true
    val total = stretch.count { it }
    require(total > 0 && extra >= 0 && limit > 0)
    val output = size + extra
    val samples = minOf(output, limit)
    val map = IntArray(samples)
    var sample = 0
    var elastic = 0
    for (i in 0 until size) {
        if (stretch[i]) elastic++
        val end = i + 1 + elastic * extra / total
        while (sample < samples && (2 * sample + 1) * output < 2 * samples * end) {
            map[sample++] = i
        }
    }
    return map
}

internal fun stretchedImage(image: Bitmap, marks: List<List<IntRange>>, wide: Boolean): Bitmap {
    val w = image.width
    val h = image.height
    val dx = if (wide) w else 0
    val dy = if (wide) 0 else h
    val scale = minOf(1f, 768f / (w+dx), 384f / (h+dy))
    val xs = previewAxis(w, marks[0], dx, maxOf(1, ((w+dx)*scale).toInt()))
    val ys = previewAxis(h, marks[1], dy, maxOf(1, ((h+dy)*scale).toInt()))
    val row = IntArray(w)
    val pixels = IntArray(xs.size * ys.size)
    for (y in ys.indices) {
        image.getPixels(row, 0, w, 0, ys[y], w, 1)
        for (x in xs.indices) pixels[y * xs.size + x] = row[xs[x]]
    }
    return Bitmap.createBitmap(pixels, xs.size, ys.size, Bitmap.Config.ARGB_8888)
}

@Composable
private fun StretchPreview(image: Bitmap, marks: List<List<IntRange>>) {
    var wide by remember { mutableStateOf(true) }
    val preview by produceState<Bitmap?>(null, image, marks.take(2), wide) {
        value = null
        delay(120)
        value = withContext(Dispatchers.Default) { stretchedImage(image, marks, wide) }
    }
    Row {
        TextButton(onClick = { wide = true }, enabled = !wide) { Text("2× width") }
        TextButton(onClick = { wide = false }, enabled = wide) { Text("2× height") }
    }
    Box(Modifier.fillMaxWidth().height(108.dp)) {
        preview?.let { Image(it.asImageBitmap(), "Stretched preview", Modifier.fillMaxSize()) }
    }
}

private data class PatchSource(val image: Bitmap, val marks: List<String>)

private fun readSource(file: File): PatchSource {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, opts)
    require(opts.outMimeType == "image/png" && opts.outWidth in 1..4096 && opts.outHeight in 1..4096 &&
        opts.outWidth * opts.outHeight <= 4000000) { "Choose a PNG up to 4 MP and 4096 pixels per side" }
    val src = requireNotNull(BitmapFactory.decodeFile(file.path))
    require(src.ninePatchChunk == null) { "Choose a source PNG, not a compiled resource" }
    val bordered = file.name.endsWith(".9.png", true)
    val w = src.width - if (bordered) 2 else 0
    val h = src.height - if (bordered) 2 else 0
    require(w > 0 && h > 0) { "Missing image interior" }
    fun edge(n: Int, pixel: (Int) -> Int): String {
        if (!bordered) return "0-${n-1}"
        val ranges = mutableListOf<String>()
        var start = -1
        for (i in 0..n) {
            val color = if (i == n) 0 else pixel(i+1)
            require(color == android.graphics.Color.BLACK || color ushr 24 == 0) { "Unsupported border color" }
            if (color != 0 && color ushr 24 != 0) {
                if (start < 0) start = i
            } else if (start >= 0) {
                ranges.add("$start-${i-1}")
                start = -1
            }
        }
        return ranges.joinToString(",")
    }
    val marks = listOf(edge(w) { src.getPixel(it,0) }, edge(h) { src.getPixel(0,it) },
        edge(w) { src.getPixel(it,h+1) }, edge(h) { src.getPixel(w+1,it) })
    return PatchSource(if (bordered) Bitmap.createBitmap(src,1,1,w,h) else src, marks)
}

private fun writePatch(file: File, image: Bitmap, marks: List<List<IntRange>>): File {
    val w = image.width
    val h = image.height
    val out = Bitmap.createBitmap(w+2,h+2,Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).drawBitmap(image, null, android.graphics.Rect(1,1,w+1,h+1), null)
    marks.forEachIndexed { side, ranges ->
        for (range in ranges) for (p in range) {
            val x = when (side) { 1 -> 0; 3 -> w+1; else -> p+1 }
            val y = when (side) { 0 -> 0; 2 -> h+1; else -> p+1 }
            out.setPixel(x,y,android.graphics.Color.BLACK)
        }
    }
    val target = File(file.parentFile, file.nameWithoutExtension.removeSuffix(".9") + "-edited.9.png")
    check(target.createNewFile()) { "Output already exists. Rename it before saving again." }
    try {
        target.outputStream().use { check(out.compress(Bitmap.CompressFormat.PNG,100,it)) }
    } catch (e: Exception) {
        target.delete()
        throw e
    }
    return target
}

@Composable
internal fun PatchDialog(file: File, close: () -> Unit, notify: (String) -> Unit) {
    var data by remember(file) { mutableStateOf<PatchSource?>(null) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(file) {
        runCatching { withContext(Dispatchers.IO) { readSource(file) } }
            .onSuccess { data = it }.onFailure { error = it.message ?: "Cannot open PNG" }
    }
    val image = data?.image
    var marks by remember(data) { mutableStateOf(data?.marks.orEmpty()) }
    val parsed = remember(marks,image) {
        if (image == null) null else runCatching {
            marks.mapIndexed { i, s ->
                if (i >= 2 && s.isBlank()) emptyList()
                else parseMarks(s, if (i%2 == 0) image.width else image.height)
                    .also { require(i < 2 || it.size == 1) }
            }
        }.getOrNull()
    }
    AlertDialog(onDismissRequest = { if (!saving) close() }, title = { Text("NinePatch") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (image != null) {
                    Image(image.asImageBitmap(), file.name, Modifier.fillMaxWidth().height(96.dp))
                    Text("${image.width} × ${image.height} · Inclusive pixels from 0. Separate stretch ranges with commas. Content bounds are optional.")
                    if (parsed != null) StretchPreview(image, parsed)
                    marks.forEachIndexed { i, value ->
                        OutlinedTextField(value, { next ->
                            marks = marks.toMutableList().apply { set(i,next) }
                            error = null
                        }, enabled = !saving, singleLine = true, label = {
                            Text(listOf("Stretch X","Stretch Y","Content X","Content Y")[i])
                        })
                    }
                    if (parsed == null) Text("Check ranges, e.g. 0-2,5-7", color = MaterialTheme.colorScheme.error)
                } else if (error == null) Text("Opening…")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }, dismissButton = { TextButton(close, enabled = !saving) { Text("Close") } },
        confirmButton = {
            TextButton(enabled = parsed != null && !saving, onClick = {
                if (image != null && parsed != null && !saving) {
                    saving = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { writePatch(file,image,parsed) } }
                            .onSuccess { notify("Saved ${it.name}"); close() }
                            .onFailure { error = it.message ?: "Save failed" }
                        saving = false
                    }
                }
            }) { Text(if (saving) "Saving…" else "Save copy") }
        })
}

internal data class FlowEdge(val start: Int, val end: Int, val label: String, val lane: Int = 0)

internal fun flowEdges(steps: List<FlowStep>): List<FlowEdge> {
    val lanes = IntArray(6) { -1 }
    val edges = mutableListOf<FlowEdge>()
    steps.forEachIndexed { i, step ->
        step.exits.forEach { (label, target) ->
            if (label != "Next" || target != i + 1) edges.add(FlowEdge(i, target, label))
        }
    }
    return edges.sortedBy { minOf(it.start, it.end) }.map { edge ->
        val first = minOf(edge.start, edge.end)
        val free = lanes.indexOfFirst { it < first }
        val lane = if (free >= 0) free else lanes.indices.minBy { lanes[it] }
        lanes[lane] = maxOf(lanes[lane], edge.start, edge.end)
        edge.copy(lane = lane)
    }
}

@Composable
private fun FlowGraph(steps: List<FlowStep>) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var selected by remember(steps) { mutableIntStateOf(0) }
    var zoom by remember { mutableIntStateOf(100) }
    val scale = zoom / 100f
    val edges = remember(steps) { flowEdges(steps) }
    val emphasis = MaterialTheme.colorScheme.primary
    val normal = MaterialTheme.colorScheme.outline
    val warning = MaterialTheme.colorScheme.error
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        var explain by remember { mutableStateOf(false) }
        if (explain) InstructionGuide(steps[selected].code.takeWhile { !it.isWhitespace() }) { explain = false }
        TextButton({ explain = true }) { Text("Explain") }
        TextButton({ zoom -= 20 }, enabled = zoom > 60) { Text("−") }
        TextButton({ zoom = 100 }) { Text("$zoom%") }
        TextButton({ zoom += 20 }, enabled = zoom < 160) { Text("+") }
        TextButton({ scope.launch { state.scrollToItem(selected) } }) { Text("Find #${selected+1}") }
    }
    Text(steps[selected].code, maxLines = 2, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall)
    key(selected) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (steps[selected].exits.isEmpty()) Text("End of path")
            steps[selected].exits.forEach { (label, target) ->
                TextButton(onClick = {
                    selected = target
                    scope.launch { state.scrollToItem(target) }
                }) { Text("$label → ${target+1}") }
            }
        }
    }
    val gutter = (72 * scale).dp
    val height = (80 * scale).dp
    val visibleEdges = remember(edges, selected) {
        if (edges.size > 600) edges.filter { it.start == selected }
        else edges.sortedBy { it.start == selected }
    }
    if (edges.size > 600) Text("Branch lines for selected instruction only", style = MaterialTheme.typography.labelSmall)
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().drawBehind {
        val info = state.layoutInfo.visibleItemsInfo
        val first = info.firstOrNull() ?: return@drawBehind
        val last = info.last()
        val h = first.size.toFloat()
        val x = gutter.toPx()
        val unit = 1.dp.toPx() * scale
        fun center(index: Int) = first.offset + (index - first.index + .5f) * h
        for (edge in visibleEdges) {
            if (maxOf(edge.start,edge.end) < first.index || minOf(edge.start,edge.end) > last.index) continue
            val active = edge.start == selected
            val color = when {
                edge.label.startsWith("Catch") -> warning
                active -> emphasis
                else -> normal
            }.copy(alpha = if (active) 1f else .42f)
            val width = unit * if (active) 2.4f else 1.3f
            val lane = x - (14 + edge.lane * 10) * unit
            val y = center(edge.start) + 8 * unit
            val dest = center(edge.end) - 8 * unit
            drawLine(color, Offset(x,y), Offset(lane,y), width)
            drawLine(color, Offset(lane,y), Offset(lane,dest), width)
            drawLine(color, Offset(lane,dest), Offset(x,dest), width)
            for (sign in -1..1 step 2)
                drawLine(color, Offset(x - 5*unit,dest + sign*4*unit), Offset(x,dest), width)
        }
        for (item in info) {
            if (steps[item.index].exits["Next"] != item.index + 1) continue
            val mid = (x + size.width) / 2
            val bottom = item.offset + h
            drawLine(normal, Offset(mid,bottom-10*unit), Offset(mid,bottom+10*unit), 2*unit)
            for (sign in -1..1 step 2)
                drawLine(normal, Offset(mid+sign*4*unit,bottom+4*unit), Offset(mid,bottom+10*unit), 2*unit)
        }
    }) {
        itemsIndexed(steps) { i, step ->
            OutlinedCard(onClick = { selected = i },
                modifier = Modifier.fillMaxWidth().height(height).padding(start = gutter, top = (10*scale).dp, bottom = (10*scale).dp),
                colors = CardDefaults.outlinedCardColors(containerColor = if (selected == i)
                    MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                Text("${i+1}   ${step.code}", Modifier.padding((6*scale).dp), fontSize = (13*scale).sp,
                    lineHeight = (16*scale).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
