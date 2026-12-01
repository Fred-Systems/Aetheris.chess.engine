@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.fredsystems.aetheris

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.fredsystems.aetheris.domain.model.PieceColor
import com.fredsystems.aetheris.domain.model.EngineMode
import com.fredsystems.aetheris.domain.model.EngineOptions
import com.fredsystems.aetheris.domain.model.TimeControl
import com.fredsystems.aetheris.ui.analysis.AnalysisScreen
import com.fredsystems.aetheris.ui.board.ChessBoard
import com.fredsystems.aetheris.ui.board.BoardArrow
import com.fredsystems.aetheris.ui.board.EvaluationBar
import com.fredsystems.aetheris.ui.notebook.NotebookScreen
import com.fredsystems.aetheris.ui.settings.ExternalEnginesScreen
import com.fredsystems.aetheris.ui.settings.SettingsScreen
import com.fredsystems.aetheris.ui.sim.SimScreen
import com.fredsystems.aetheris.ui.theme.AetherisTheme
import com.fredsystems.aetheris.ui.theme.BoardThemes
import com.fredsystems.aetheris.viewmodel.GameNotebookViewModel
import com.fredsystems.aetheris.viewmodel.GameViewModel
import com.fredsystems.aetheris.viewmodel.PlayMode
import com.fredsystems.aetheris.viewmodel.SimViewModel
import com.fredsystems.aetheris.updater.GitHubUpdater
import com.fredsystems.aetheris.engine.process.StockfishEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onDestroy() {
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val crashReportPending = CrashDiagnostics.initialize(this)

        // Construct ViewModels before Compose starts taking its initial snapshot.
        // Their constructors initialize mutableStateOf fields and perform startup
        // work; doing that from viewModel() inside composition can publish state
        // into an unapplied snapshot and crash on Android 11 during first launch.
        val vm = ViewModelProvider(this, GameViewModelFactory(applicationContext))[GameViewModel::class.java]
        val simVm = ViewModelProvider(this, SimViewModelFactory(applicationContext))[SimViewModel::class.java]
        val notebookVm = ViewModelProvider(this, NotebookViewModelFactory(applicationContext))[GameNotebookViewModel::class.java]

        setContent {
            var showCrashReportPrompt by remember { mutableStateOf(crashReportPending) }
            AetherisTheme {
                val navController = rememberNavController()
                val nnueImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    uri?.let { selectedUri ->
                        runCatching {
                            val pending = File(filesDir, "nnue/import_pending.bin")
                            pending.parentFile?.mkdirs()
                            contentResolver.openInputStream(selectedUri)?.use { input ->
                                pending.outputStream().use { output -> input.copyTo(output) }
                            } ?: error("Could not open the selected file")
                            vm.loadCustomNnue(pending.absolutePath)
                            pending.delete()
                        }
                    }
                }
                val updater = remember { GitHubUpdater(this) }
                val settings by vm.settings
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = baseDensity.density * settings.uiScale,
                        fontScale = baseDensity.fontScale
                    )
                ) {
                    NavHost(navController = navController, startDestination = "splash") {
                        composable("splash") {
                            SplashScreen {
                                navController.navigate("game") { popUpTo("splash") { inclusive = true } }
                            }
                        }
                        composable("game") { GameScreen(vm, navController) }
                        composable("settings") {
                            SettingsScreen(
                                vm,
                                onCheckUpdate = {
                                    CoroutineScope(Dispatchers.Main).launch {
                                        val (isNewer, url) = updater.checkForUpdate()
                                        if (isNewer && url != null) updater.downloadAndInstall(url)
                                    }
                                },
                                onOpenSim = { navController.navigate("sim") },
                                onOpenNotebook = { navController.navigate("notebook") },
                                onOpenExternal = { navController.navigate("external") },
                                onImportNnue = { nnueImportLauncher.launch(arrayOf("application/octet-stream", "application/x-binary", "*/*")) },
                                onExportCrashReport = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "Aetheris crash report")
                                        putExtra(Intent.EXTRA_TEXT, CrashDiagnostics.readReport(this@MainActivity))
                                    }
                                    startActivity(Intent.createChooser(share, "Send Aetheris crash report"))
                                }
                            )
                        }
                        composable("analysis") { AnalysisScreen(vm) }
                        composable("sim") { SimScreen(simVm, onBack = { navController.popBackStack() }, onOpenAnalysis = { record -> vm.openNotebookRecord(record); navController.navigate("analysis") }) }
                        composable("notebook") { NotebookScreen(notebookVm, onBack = { navController.popBackStack() }, onOpenAnalysis = { record -> vm.openNotebookRecord(record); navController.navigate("analysis") }) }
                        composable("external") { ExternalEnginesScreen() }
                    }
                    if (showCrashReportPrompt) {
                        Dialog(
                            onDismissRequest = {
                                CrashDiagnostics.acknowledgeCrashReport(this@MainActivity)
                                showCrashReportPrompt = false
                            },
                            properties = DialogProperties(usePlatformDefaultWidth = false)
                        ) {
                            Surface(
                                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(12.dp),
                                shape = RoundedCornerShape(20.dp),
                                color = Color(0xFF171421)
                            ) {
                                Column(Modifier.fillMaxSize().padding(16.dp)) {
                                    Text("Aetheris crash report", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF2EEFF))
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "The previous run appears to have ended unexpectedly. This report includes saved engine stages, Java stack traces, and native fatal-signal details when available.",
                                        color = Color(0xFFB9B2CE), fontSize = 13.sp
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Surface(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp), color = Color(0xFF0C0B10)
                                    ) {
                                        Text(
                                            text = CrashDiagnostics.readReport(this@MainActivity),
                                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
                                            color = Color(0xFFE6E1F2), fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp, lineHeight = 13.sp
                                        )
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                CrashDiagnostics.acknowledgeCrashReport(this@MainActivity)
                                                showCrashReportPrompt = false
                                            }
                                        ) { Text("Later") }
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                val share = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_SUBJECT, "Aetheris full crash diagnostics")
                                                    putExtra(Intent.EXTRA_TEXT, CrashDiagnostics.readReport(this@MainActivity))
                                                }
                                                CrashDiagnostics.acknowledgeCrashReport(this@MainActivity)
                                                showCrashReportPrompt = false
                                                startActivity(Intent.createChooser(share, "Export Aetheris crash diagnostics"))
                                            }
                                        ) { Text("Export report") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SplashScreen(onFinished: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "galaxy")
    val driftA by transition.animateFloat(-120f, 920f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "driftA")
    val driftB by transition.animateFloat(900f, -180f, infiniteRepeatable(tween(6800, easing = LinearEasing)), label = "driftB")
    val rotation by transition.animateFloat(-18f, 18f, infiniteRepeatable(tween(4200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "rotation")
    val pulse by transition.animateFloat(0.72f, 1.08f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "pulse")
    LaunchedEffect(Unit) { delay(2600); onFinished() }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF050611), Color(0xFF151038), Color(0xFF080A20), Color(0xFF02030A)))
        )
    ) {
        val w = maxWidth
        val h = maxHeight
        Box(Modifier.offset(x = w * 0.10f, y = h * 0.18f).size(240.dp).background(Color(0x332D48B8), RoundedCornerShape(200.dp)))
        Box(Modifier.offset(x = w * 0.52f, y = h * 0.48f).size(190.dp).background(Color(0x222B8BBD), RoundedCornerShape(200.dp)))
        repeat(48) { index ->
            val x = ((index * 73) % 100) / 100f
            val y = ((index * 137) % 100) / 100f
            Box(
                Modifier.offset(x = w * x, y = h * y).size(if (index % 7 == 0) 2.5.dp else 1.4.dp)
                    .background(Color(0xFFD9E5FF), RoundedCornerShape(50))
            )
        }
        val pieces = listOf("♞", "♜", "♝", "♛", "♟", "♚")
        pieces.forEachIndexed { i, piece ->
            val x = when (i % 3) { 0 -> w * 0.12f; 1 -> w * 0.52f; else -> w * 0.78f }
            val y = when (i % 2) { 0 -> driftA.dp; else -> driftB.dp }
            Text(
                piece,
                modifier = Modifier.offset(x = x, y = y).graphicsLayer {
                    rotationZ = rotation * (if (i % 2 == 0) 1f else -1f)
                    alpha = 0.35f + (pulse - 0.72f) * 0.9f
                    scaleX = 0.85f + i * 0.06f
                    scaleY = 0.85f + i * 0.06f
                },
                color = if (i % 2 == 0) Color(0xFFD7D8FF) else Color(0xFF8EA8FF),
                fontSize = (34 + i * 7).sp
            )
        }
        Column(
            Modifier.align(Alignment.Center).graphicsLayer { scaleX = pulse; scaleY = pulse },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.mipmap.ic_launcher),
                contentDescription = "Aetheris app icon",
                modifier = Modifier.size(88.dp)
            )
            Spacer(Modifier.height(14.dp))
            Text("AETHERIS", fontSize = 31.sp, letterSpacing = 6.sp, fontWeight = FontWeight.Black, color = Color(0xFFF3F0FF))
            Text("CHESS ENGINE", fontSize = 10.sp, letterSpacing = 4.sp, color = Color(0xFF9FA8D8))
        }
        Text(
            "Aetheris · Developed by Fred-Systems",
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp),
            textAlign = TextAlign.Center,
            color = Color(0xFFB8B8D8),
            fontSize = 12.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
fun GameScreen(vm: GameViewModel, navController: androidx.navigation.NavController) {
    val bookImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importOpeningBook)
    }
    val state by vm.boardState
    val eval by vm.evaluation
    val thinking by vm.engineThinking
    val opts by vm.options
    val mode by vm.mode
    val evalVisible by vm.evalVisible
    val bestMoveUci = vm.bestMoveUci.value
    val liveAnalysisLines = vm.analysisLines.value
    val flipped by vm.flipped
    val settings by vm.settings
    val appContext = LocalContext.current.applicationContext
    val stockfish = remember(appContext) { StockfishEngine(appContext) }
    var stockfishStatus by remember { mutableStateOf(if (stockfish.isInstalled()) "Stockfish ${stockfish.installedVersion()} installed" else "Stockfish is not installed") }
    var stockfishDownloading by remember { mutableStateOf(false) }
    val downloadScope = rememberCoroutineScope()
    val whiteTime by vm.whiteTimeMs
    val blackTime by vm.blackTimeMs
    val timeControl = vm.timeControlSeconds.value
    var showNewGame by remember { mutableStateOf(false) }
    var showEnginePicker by remember { mutableStateOf(false) }
    var showOpeningBookSettings by remember { mutableStateOf(false) }
    val mainScrollState = rememberScrollState()
    var showOpeningBookPrompt by remember(settings.openingBookPromptShown) { mutableStateOf(!settings.openingBookPromptShown) }
    var showPlayFromHere by remember { mutableStateOf(false) }
    var showQuickEngineOptions by remember { mutableStateOf(false) }
    var boardLocked by remember { mutableStateOf(false) }
    val historyIndex by vm.historyIndex
    val historyLength by vm.historyLength
    val configuration = LocalConfiguration.current
    var pgnExpanded by remember(settings.showPgnPanel, configuration.screenWidthDp) { mutableStateOf(configuration.screenWidthDp >= 600 && settings.showPgnPanel) }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E0C14), Color(0xFF141020), Color(0xFF0A0910))
                )
            )
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 14.dp).verticalScroll(mainScrollState, enabled = !boardLocked)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Aetheris", fontSize = 21.sp, fontWeight = FontWeight.Black, color = Color(0xFFF2EEFF), maxLines = 1, softWrap = false)
                    Text(
                        if (mode == PlayMode.PLAY) "Play vs Engine" else "Analysis Board",
                        fontSize = 10.sp,
                        color = Color(0xFF9B93B8)
                    )
                }
                IconButton(onClick = { showNewGame = true }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.Refresh, "New game", tint = Color(0xFFB9A8FF), modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = { vm.undoMove() }, enabled = historyIndex >= historyLength - 1, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.Undo, "Undo move", tint = Color(0xFFB9A8FF), modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = { vm.forceEngineMove() }, enabled = historyIndex >= historyLength - 1, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.AutoAwesome, "Force engine move", tint = Color(0xFFB9A8FF), modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = { vm.toggleFlip() }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.SwapVert, "Flip board", tint = if (flipped) Color(0xFFB9A8FF) else Color(0xFFC9C1E5), modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = { showEnginePicker = true }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.Psychology, "Choose engine", tint = Color(0xFFB9A8FF), modifier = Modifier.size(19.dp))
                }
                Box(
                    Modifier.size(30.dp).combinedClickable(
                        onClick = {
                            val bookAvailable = vm.openingBookStatus.value.contains("Opening book installed", true) ||
                                vm.openingBookStatus.value.contains("database installed", true) ||
                                vm.openingBookStatus.value.contains("Opening book imported", true)
                            if (!settings.openingBookEnabled && !bookAvailable) showOpeningBookPrompt = true
                            else vm.updateSettings(settings.copy(openingBookEnabled = !settings.openingBookEnabled, openingBookPromptShown = true))
                        },
                        onLongClick = { showOpeningBookSettings = true }
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.MenuBook, "Toggle opening book · hold for settings", tint = if (settings.openingBookEnabled) Color(0xFF7CDBA1) else Color(0xFFC9C1E5), modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = { vm.toggleEval() }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        if (evalVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                        "Toggle evaluation bar",
                        tint = if (evalVisible) Color(0xFFB9A8FF) else Color(0xFFC9C1E5),
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = { navController.navigate("settings") }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.Settings, "Settings", tint = Color(0xFFC9C1E5), modifier = Modifier.size(19.dp))
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeChip("Play", mode == PlayMode.PLAY, Modifier.weight(1f)) { vm.setMode(PlayMode.PLAY) }
                Button(
                    onClick = { vm.setMode(PlayMode.ANALYSIS); navController.navigate("analysis") },
                    modifier = Modifier.weight(1f)
                ) { Text("Analysis") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { navController.navigate("sim") },
                    modifier = Modifier.weight(1f)
                ) { Text("Engine match") }
                OutlinedButton(
                    onClick = { showPlayFromHere = true },
                    enabled = historyIndex >= historyLength - 1,
                    modifier = Modifier.weight(1f)
                ) { Text("Play from Here") }
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF1A1626),
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth().height(58.dp)
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 15.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(Modifier.weight(1f).padding(end = 6.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = if (thinking) "${when (settings.selectedEngine) { "morrow" -> "Morrow"; "caissa" -> "Caissa"; "stockfish" -> "Stockfish"; "aetheris_rapid" -> "Aetheris Rapid"; "aetheris_classic" -> "Aetheris Classic"; else -> "Aetheris Tactical" }} · thinking · depth ${opts.depth}" else "${when (settings.selectedEngine) { "morrow" -> "Morrow"; "caissa" -> "Caissa"; "stockfish" -> "Stockfish"; "aetheris_rapid" -> "Aetheris Rapid"; "aetheris_classic" -> "Aetheris Classic"; else -> "Aetheris Tactical" }} · depth ${opts.depth}",
                            color = if (thinking) Color(0xFFB9A8FF) else Color(0xFFB9B2CE),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(if (state.sideToMove == PieceColor.WHITE) "White to move" else "Black to move", color = Color(0xFFF2EEFF), fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1)
                        if (timeControl > 0 && mode == PlayMode.PLAY) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                ClockPill(formatClock(whiteTime), state.sideToMove == PieceColor.WHITE)
                                ClockPill(formatClock(blackTime), state.sideToMove == PieceColor.BLACK)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                // Size the board from the available width, not the leftover screen height.
                // The parent remains scrollable on short displays, preserving a large board
                // without allowing a drag gesture to resize or scroll the board viewport.
                val widthLimit = (maxWidth - if (evalVisible) 52.dp else 22.dp).coerceAtLeast(160.dp)
                val boardSize = (widthLimit * settings.boardScale.coerceIn(0.75f, 3f))
                    .coerceIn(160.dp, widthLimit)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (evalVisible) {
                        EvaluationBar(score = eval, modifier = Modifier.height(boardSize).width(22.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    ChessBoard(
                        board = state,
                        onSquareClick = { if (historyIndex >= historyLength - 1) vm.onSquareClick(it) },
                        modifier = Modifier.size(boardSize),
                        pieceSet = settings.pieceSet,
                        boardTheme = BoardThemes.byId(settings.boardTheme),
                        flipped = flipped,
                        blindfold = settings.blindfoldMode,
                        onBoardLongPress = { showQuickEngineOptions = true },
                        arrows = if (!settings.showBestMoveArrow && !settings.showEngineThinkingArrows) emptyList() else {
                            val candidates = if (settings.showEngineThinkingArrows) liveAnalysisLines.take(5) else liveAnalysisLines.take(1)
                            val colors = listOf(Color(0xFF35D07F), Color(0xFF3399FF), Color(0xFFFFB020), Color(0xFFB56BFF), Color(0xFFFF5252))
                            candidates.mapIndexedNotNull { lineIndex, line ->
                                val uci = line.moves.firstOrNull() ?: return@mapIndexedNotNull null
                                if (uci.length < 4) return@mapIndexedNotNull null
                                BoardArrow((uci[1] - '1') * 8 + (uci[0] - 'a'), (uci[3] - '1') * 8 + (uci[2] - 'a'), colors[lineIndex % colors.size])
                            }
                        }
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { vm.goToStart() }, enabled = historyIndex > 0, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Outlined.FirstPage, "Go to beginning", tint = if (historyIndex > 0) Color(0xFFB9A8FF) else Color(0xFF625B70))
                }
                IconButton(onClick = { vm.goToHistoryIndex(historyIndex - 1) }, enabled = historyIndex > 0, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Outlined.ChevronLeft, "Previous move", tint = if (historyIndex > 0) Color(0xFFB9A8FF) else Color(0xFF625B70))
                }
                Text("${historyIndex} / ${historyLength - 1}", color = Color(0xFFB9B2CE), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp))
                IconButton(onClick = { vm.goToHistoryIndex(historyIndex + 1) }, enabled = historyIndex < historyLength - 1, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Outlined.ChevronRight, "Next move", tint = if (historyIndex < historyLength - 1) Color(0xFFB9A8FF) else Color(0xFF625B70))
                }
                IconButton(onClick = { vm.goToEnd() }, enabled = historyIndex < historyLength - 1, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Outlined.LastPage, "Go to latest position", tint = if (historyIndex < historyLength - 1) Color(0xFFB9A8FF) else Color(0xFF625B70))
                }
                IconButton(
                    onClick = { boardLocked = !boardLocked },
                    modifier = Modifier.size(34.dp).background(Color(0xFF1A1626), RoundedCornerShape(10.dp))
                ) {
                    Icon(
                        if (boardLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                        contentDescription = if (boardLocked) "Unlock scrolling at current position" else "Lock scrolling at current position",
                        tint = if (boardLocked) Color(0xFF7CDBA1) else Color(0xFFB9A8FF),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (historyIndex < historyLength - 1) {
                Text("Game history · read-only", color = Color(0xFFE0B878), fontSize = 11.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { pgnExpanded = !pgnExpanded }, modifier = Modifier.fillMaxWidth()) {
                Text(if (pgnExpanded) "Hide PGN / move notebook" else "Show PGN / move notebook")
            }
            if (pgnExpanded) {
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Color(0xFF1A1626)) {
                    Column(Modifier.padding(12.dp).heightIn(max = 150.dp).verticalScroll(rememberScrollState())) {
                        Text("Game notation (PGN)", color = Color(0xFFF2EEFF), fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(vm.currentPgn(), color = Color(0xFFB9B2CE), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vm.copyPgn() }, modifier = Modifier.weight(1f)) { Text("Copy PGN") }
                            Button(onClick = { vm.saveCurrentGame() }, modifier = Modifier.weight(1f)) { Text("Save game") }
                        }
                        if (vm.pgnStatus.value.isNotBlank()) Text(vm.pgnStatus.value, color = Color(0xFFB9A8FF), fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

        }
    }

    if (showEnginePicker) {
        EnginePickerDialog(settings.selectedEngine, { engine ->
            vm.updateSettings(settings.copy(selectedEngine = engine))
            showEnginePicker = false
        }, { showEnginePicker = false })
    }

    if (showOpeningBookPrompt) {
        AlertDialog(
            onDismissRequest = {
                vm.updateSettings(settings.copy(openingBookEnabled = false, openingBookPromptShown = true))
                showOpeningBookPrompt = false
            },
            title = { Text("Download the opening book?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Aetheris can use the Lichess opening database to choose established opening moves and show opening continuations.")
                    Text("Recommended · Download now", color = Color(0xFF7CDBA1), fontWeight = FontWeight.SemiBold)
                    Text(vm.openingBookStatus.value, color = Color(0xFF9B93B8), fontSize = 12.sp)
                    Divider(color = Color(0xFF393248), modifier = Modifier.padding(vertical = 4.dp))
                    Text("You can also add Stockfish as an independent engine for Play or either side in Engine Arena.", color = Color(0xFF9B93B8), fontSize = 12.sp)
                    Text(stockfishStatus, color = Color(0xFFB9A8FF), fontSize = 11.sp)
                    OutlinedButton(
                        onClick = {
                            if (!stockfishDownloading) downloadScope.launch {
                                stockfishDownloading = true
                                stockfishStatus = "Checking official Stockfish release…"
                                try {
                                    val version = stockfish.installLatest { stockfishStatus = it }
                                    stockfishStatus = "Stockfish $version installed and ready"
                                    vm.onStockfishInstalled()
                                } catch (error: Exception) {
                                    stockfishStatus = "Stockfish download failed: ${error.message ?: error.javaClass.simpleName}"
                                } finally {
                                    stockfishDownloading = false
                                }
                            }
                        },
                        enabled = !stockfishDownloading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (stockfishDownloading) "Downloading Stockfish…" else if (stockfish.isInstalled()) "Update Stockfish" else "Download Stockfish") }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.updateSettings(settings.copy(openingBookEnabled = true, openingBookPromptShown = true))
                    vm.downloadOpeningBook()
                    showOpeningBookPrompt = false
                }) { Text("Download opening book") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.updateSettings(settings.copy(openingBookEnabled = false, openingBookPromptShown = true))
                    showOpeningBookPrompt = false
                }) { Text("Not now") }
            }
        )
    }

    if (showOpeningBookSettings) {
        AlertDialog(
            onDismissRequest = { showOpeningBookSettings = false },
            title = { Text("Opening book settings") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Opening database", fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Use opening book during Play", color = Color(0xFFE7E1FA), modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.openingBookEnabled,
                            onCheckedChange = { vm.updateSettings(settings.copy(openingBookEnabled = it, openingBookPromptShown = true)) }
                        )
                    }
                    Text("Current source: Lichess public openings TSV (or your imported TSV file)", color = Color(0xFF9B93B8), fontSize = 12.sp)
                    Text("Choose move selection", fontWeight = FontWeight.SemiBold)
                    listOf("random" to "Random good", "top" to "Top move", "unorthodox" to "Unorthodox", "aggressive" to "Aggressive").forEach { (id, label) ->
                        ModeChip(label, settings.openingBookPolicy == id, Modifier.fillMaxWidth()) {
                            vm.updateSettings(settings.copy(openingBookPolicy = id))
                        }
                    }
                    Divider()
                    Text("Opening book arrows in Analysis", fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Show continuations", color = Color(0xFFE7E1FA), modifier = Modifier.weight(1f))
                        Switch(checked = settings.showOpeningBookArrows, onCheckedChange = { vm.updateSettings(settings.copy(showOpeningBookArrows = it)) })
                    }
                    Text(vm.openingBookStatus.value, color = Color(0xFFB9A8FF), fontSize = 11.sp)
                    Text("Stockfish · ${stockfishStatus}", color = Color(0xFF9B93B8), fontSize = 11.sp)
                    OutlinedButton(
                        onClick = {
                            if (!stockfishDownloading) downloadScope.launch {
                                stockfishDownloading = true
                                stockfishStatus = "Checking official Stockfish release…"
                                try {
                                    val version = stockfish.installLatest { stockfishStatus = it }
                                    stockfishStatus = "Stockfish $version installed and ready"
                                } catch (error: Exception) {
                                    stockfishStatus = "Stockfish download failed: ${error.message ?: error.javaClass.simpleName}"
                                } finally {
                                    stockfishDownloading = false
                                }
                            }
                        },
                        enabled = !stockfishDownloading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (stockfishDownloading) "Downloading Stockfish…" else if (stockfish.isInstalled()) "Update Stockfish" else "Download Stockfish") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.downloadOpeningBook() }, modifier = Modifier.weight(1f)) { Text("Download Lichess") }
                        OutlinedButton(onClick = { bookImportLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*")) }, modifier = Modifier.weight(1f)) { Text("Import TSV") }
                    }
                    if (!vm.openingBookStatus.value.contains("No opening book", true) && (vm.openingBookStatus.value.contains("installed", true) || vm.openingBookStatus.value.contains("imported", true))) {
                        TextButton(onClick = { vm.removeOpeningBook() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Remove installed opening book")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showOpeningBookSettings = false }) { Text("Done") } }
        )
    }

    if (showQuickEngineOptions) {
        QuickEngineOptionsDialog(
            current = opts,
            selectedEngine = settings.selectedEngine,
            onDismiss = { showQuickEngineOptions = false },
            onApply = { updated ->
                vm.updateOptions(updated)
                showQuickEngineOptions = false
            },
            onReset = {
                vm.updateOptions(EngineOptions())
                showQuickEngineOptions = false
            }
        )
    }

    if (showPlayFromHere) {
        PlayFromHereDialog(
            currentTimeControl = settings.timeControl,
            currentDepth = opts.depth,
            onDismiss = { showPlayFromHere = false },
            onStart = { color, tc, depth ->
                vm.startGameFromHere(color, tc, depth, EngineMode.PURE_CLASSICAL)
                showPlayFromHere = false
            }
        )
    }

    if (showNewGame) {
        NewGameDialog(
            defaultColor = when (vm.playerColor.value) {
                PieceColor.WHITE -> "white"
                PieceColor.BLACK -> "black"
            },
            currentTimeControl = settings.timeControl,
            currentEngine = settings.selectedEngine,
            onDismiss = { showNewGame = false },
            onStart = { color, tc, depth, engine ->
                vm.updateSettings(vm.settings.value.copy(timeControl = tc, selectedEngine = engine, openingBookPromptShown = true))
                vm.updateOptions(vm.options.value.copy(depth = depth))
                vm.newGame(color)
                showNewGame = false
            }
        )
    }
}

@Composable
private fun EnginePickerDialog(selectedEngine: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose your engine") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Triple("aetheris_classic", "Aetheris Classic · Default", "Default Aetheris engine; stable classical search profile"),
                    Triple("aetheris", "Aetheris Tactical", "More forcing search with static-exchange move ordering and tactical extensions"),
                    Triple("aetheris_rapid", "Aetheris Rapid", "Fast-play profile using the enhanced Aetheris search core"),
                    Triple("morrow", "Morrow", "Independent Kotlin engine with its own search and evaluation architecture"),
                    Triple("caissa", "Caissa", "Independent Kotlin chess engine"),
                    Triple("stockfish", "Stockfish", "Official downloadable Stockfish UCI engine")
                ).forEach { (id, title, description) ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selectedEngine == id) Color(0xFF302448) else Color(0xFF1A1626),
                        onClick = { onSelect(id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(title, color = Color(0xFFF2EEFF), fontWeight = FontWeight.Bold)
                            Text(description, color = Color(0xFF9B93B8), fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun QuickEngineOptionsDialog(
    current: EngineOptions,
    selectedEngine: String,
    onDismiss: () -> Unit,
    onApply: (EngineOptions) -> Unit,
    onReset: () -> Unit
) {
    var aggression by remember(current) { mutableFloatStateOf(current.aggression.toFloat()) }
    var positional by remember(current) { mutableFloatStateOf(current.positional.toFloat()) }
    var complexity by remember(current) { mutableFloatStateOf(current.complexity.toFloat()) }
    var solidity by remember(current) { mutableFloatStateOf(current.solidity.toFloat()) }
    var depth by remember(current) { mutableFloatStateOf(current.depth.toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick engine controls") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("Engine: ${when (selectedEngine) { "morrow" -> "Morrow"; "caissa" -> "Caissa Kotlin"; "aetheris_rapid" -> "Aetheris Rapid"; "aetheris_classic" -> "Aetheris Classic"; else -> "Aetheris Tactical" }}", color = Color(0xFFB9B2CE), style = MaterialTheme.typography.labelLarge)
                if (selectedEngine == "caissa" || selectedEngine == "morrow") {
                    Text("This independent engine does not expose persona sliders.", color = Color(0xFF9B93B8), fontSize = 12.sp)
                } else {
                    Text("Persona", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
                    QuickPersonalitySlider("Defensive", "Aggressive", aggression) { aggression = it }
                    QuickPersonalitySlider("Positional", "Tactical", positional) { positional = it }
                    QuickPersonalitySlider("Simplify", "Complexity", complexity) { complexity = it }
                    QuickPersonalitySlider("Solid", "Active", solidity) { solidity = it }
                }
                Text("Search depth: ${current.depth}", style = MaterialTheme.typography.labelLarge, color = Color(0xFFEDE8FF))
                Slider(value = depth, onValueChange = { depth = it }, valueRange = 1f..20f, steps = 18)
                Text("Long-press the board again any time to reopen these controls.", color = Color(0xFF9B93B8), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = {
                onApply(current.copy(
                    aggression = aggression.toInt(),
                    positional = positional.toInt(),
                    complexity = complexity.toInt(),
                    solidity = solidity.toInt(),
                    depth = depth.toInt(),
                    mode = EngineMode.PURE_CLASSICAL
                ))
            }) { Text("Apply") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onReset) { Text("Reset to default") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
private fun QuickPersonalitySlider(left: String, right: String, value: Float, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(left, color = Color(0xFFB9B2CE), style = MaterialTheme.typography.labelSmall)
            Text(right, color = Color(0xFFB9B2CE), style = MaterialTheme.typography.labelSmall)
        }
        Slider(value = value, onValueChange = onChange, valueRange = 0f..100f)
    }
}

@Composable
private fun PlayFromHereDialog(
    currentTimeControl: String,
    currentDepth: Int,
    onDismiss: () -> Unit,
    onStart: (String, String, Int) -> Unit
) {
    var color by remember { mutableStateOf("white") }
    var timeControl by remember { mutableStateOf(currentTimeControl) }
    var depth by remember { mutableStateOf(currentDepth.toFloat().coerceIn(1f, 20f)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Play from this position", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("Your color", fontSize = 12.sp, color = Color(0xFF9B93B8))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("white" to "White", "black" to "Black", "random" to "Random").forEach { (id, label) ->
                        ModeChip(label, color == id, Modifier.weight(1f)) { color = id }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Time control", fontSize = 12.sp, color = Color(0xFF9B93B8))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TimeControl.all.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            row.forEach { tc -> ModeChip(tc.label, timeControl == tc.id, Modifier.weight(1f)) { timeControl = tc.id } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Engine level", fontSize = 12.sp, color = Color(0xFF9B93B8))
                    Text("Depth ${depth.toInt()}", fontWeight = FontWeight.Bold)
                }
                Slider(value = depth, onValueChange = { depth = it }, valueRange = 1f..20f, steps = 18)
                Text("Engine: Aetheris Classic", fontSize = 12.sp, color = Color(0xFF9B93B8))
            }
        },
        confirmButton = { Button(onClick = { onStart(color, timeControl, depth.toInt()) }) { Text("Start from Here") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ClockPill(text: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (active) Color(0xFF7C4DFF) else Color(0xFF262136)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            color = if (active) Color.White else Color(0xFFB9B2CE),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}

@Composable
private fun ModeChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF7C4DFF) else Color(0xFF1E1930),
        onClick = onClick
    ) {
        Text(
            label,
            modifier = Modifier.padding(vertical = 9.dp),
            textAlign = TextAlign.Center,
            color = if (selected) Color.White else Color(0xFFB9B2CE),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun NewGameDialog(
    defaultColor: String,
    currentTimeControl: String,
    currentEngine: String,
    onDismiss: () -> Unit,
    onStart: (String, String, Int, String) -> Unit
) {
    var color by remember { mutableStateOf(defaultColor) }
    var timeControl by remember { mutableStateOf(currentTimeControl) }
    var engine by remember { mutableStateOf(currentEngine) }
    var depth by remember { mutableFloatStateOf(6f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Game", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 470.dp).verticalScroll(rememberScrollState())) {
                Text("Play as", fontSize = 12.sp, color = Color(0xFF9B93B8))
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("white" to "White", "black" to "Black", "random" to "Random").forEach { (id, label) ->
                        ModeChip(label, color == id, Modifier.weight(1f)) { color = id }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("Choose engine", fontSize = 12.sp, color = Color(0xFF9B93B8))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("aetheris_classic" to "Aetheris Classic · Default", "aetheris" to "Aetheris Tactical", "aetheris_rapid" to "Aetheris Rapid", "morrow" to "Morrow", "caissa" to "Caissa", "stockfish" to "Stockfish").forEach { (id, label) ->
                        ModeChip(label, engine == id, Modifier.fillMaxWidth()) { engine = id }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Engine strength · depth ${depth.toInt()}", fontSize = 12.sp, color = Color(0xFF9B93B8))
                Slider(value = depth, onValueChange = { depth = it }, valueRange = 1f..20f, steps = 18)
                Spacer(Modifier.height(14.dp))
                Text("Time control", fontSize = 12.sp, color = Color(0xFF9B93B8))
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    TimeControl.all.forEach { tc ->
                        ModeChip(tc.label, timeControl == tc.id) { timeControl = tc.id }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onStart(color, timeControl, depth.toInt(), engine) }) { Text("Start") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF1E1930),
        onClick = onClick
    ) {
        Row(
            Modifier.padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = Color(0xFFB9A8FF), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(label, color = Color(0xFFEDE8FF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

class GameViewModelFactory(private val context: android.content.Context) : androidx.lifecycle.ViewModelProvider.Factory {
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return GameViewModel(context) as T
    }
}
class SimViewModelFactory(private val context: android.content.Context) : androidx.lifecycle.ViewModelProvider.Factory {
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return SimViewModel(context) as T
    }
}
class NotebookViewModelFactory(private val context: android.content.Context) : androidx.lifecycle.ViewModelProvider.Factory {
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return GameNotebookViewModel(context) as T
    }
}
