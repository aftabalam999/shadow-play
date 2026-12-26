package org.navgurukul.shadowplay

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Cream = Color(0xFFFFF8EF)
private val Ink = Color(0xFF2B2118)
private val Soft = Color(0xFF7A6B5D)
private val Orange = Color(0xFFE8590C)
private val Green = Color(0xFF2B8A3E)
private val Missed = Color(0xFFC92A2A)
private val Card = Color.White
private val Line = Color(0xFFEADFD2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

private enum class Screen { Home, Play, Scores, MyClips, Titles }

/** Where the app's own update stands. */
private sealed interface Update {
    data object None : Update
    data object Ready : Update
    data class Downloading(val percent: Int) : Update
    data object Failed : Update
}

@Composable
private fun App() {
    val context = LocalContext.current
    val store = remember { ClipStore(context.applicationContext) }
    var screen by remember { mutableStateOf(Screen.Home) }
    var game by remember { mutableStateOf<Game?>(null) }
    var myClips by remember { mutableStateOf(store.mine()) }
    val mainClips = remember { store.main() }
    var chosen by remember { mutableStateOf(store.chosenTitles()) }
    val titleCounts = remember { Titles.counts(mainClips) }
    // What the game draws from: the chosen films and series, or all of them when none is chosen.
    val pool = Titles.pick(mainClips, chosen)
    val chosenCount = if (pool.size == mainClips.size) 0 else pool.map { it.film }.toSet().size
    val names = remember { mutableStateListOf("", "") }

    // Look for a newer build each time the app opens; offer it on the home screen, never mid-game.
    val updater = remember { Updater(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<Update>(Update.None) }
    LaunchedEffect(Unit) {
        if (withContext(Dispatchers.IO) { updater.check() } != null) update = Update.Ready
    }
    fun startUpdate() {
        UpdateEvents.failed.value = false
        update = Update.Downloading(0)
        scope.launch {
            val ok = withContext(Dispatchers.IO) { updater.downloadAndInstall { p -> update = Update.Downloading(p) } }
            update = if (ok) Update.Ready else Update.Failed
        }
    }
    if (UpdateEvents.failed.value && update == Update.Ready) update = Update.Failed

    Box(Modifier.fillMaxSize().background(Cream).safeDrawingPadding()) {
        when (screen) {
            Screen.Home -> HomeScreen(
                names = names,
                bundledCount = pool.size,
                titlesLabel = if (chosenCount == 0) "All ${titleCounts.size} films and series" else if (chosenCount == 1) pool.first().film else "$chosenCount films and series",
                onTitles = { screen = Screen.Titles },
                myCount = myClips.size,
                onStart = { count, onlyMine ->
                    val pool = if (onlyMine) myClips else pool + myClips
                    game = Game.start(names.toList(), pool, count)
                    screen = Screen.Play
                },
                onMyClips = { screen = Screen.MyClips },
                update = update,
                onUpdate = { startUpdate() },
            )
            Screen.Play -> game?.let { g ->
                BackHandler { screen = Screen.Home }
                PlayScreen(
                    game = g,
                    onTurn = { percent ->
                        val next = g.record(percent)
                        game = next
                        if (next.finished) screen = Screen.Scores
                    },
                    onSkipClip = {
                        val next = g.skipClip()
                        game = next
                        if (next.finished) screen = Screen.Scores
                    },
                    onQuit = { screen = Screen.Home },
                )
            }
            Screen.Scores -> game?.let { g ->
                BackHandler { screen = Screen.Home }
                ScoresScreen(g, onAgain = {
                    game = Game.start(g.players, pool + myClips, g.clips.size)
                    screen = Screen.Play
                }, onHome = { screen = Screen.Home })
            }
            Screen.Titles -> {
                BackHandler { screen = Screen.Home }
                TitlesScreen(
                    titles = titleCounts,
                    chosen = if (chosenCount == 0) emptySet() else chosen,
                    onChange = { chosen = it; store.chooseTitles(it) },
                    onBack = { screen = Screen.Home },
                )
            }
            Screen.MyClips -> {
                BackHandler { screen = Screen.Home }
                MyClipsScreen(
                    clips = myClips,
                    onAdd = { id, start, end, text, film -> store.add(id, start, end, text, film); myClips = store.mine() },
                    onRemove = { store.remove(it); myClips = store.mine() },
                    onBack = { screen = Screen.Home },
                )
            }
        }
    }
}

// ---------- Home ----------

@Composable
private fun HomeScreen(
    names: MutableList<String>,
    bundledCount: Int,
    titlesLabel: String,
    onTitles: () -> Unit,
    myCount: Int,
    onStart: (count: Int, onlyMine: Boolean) -> Unit,
    onMyClips: () -> Unit,
    update: Update,
    onUpdate: () -> Unit,
) {
    var clipCount by remember { mutableIntStateOf(5) }
    var onlyMine by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("Shadow Play", color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text("Watch a movie scene. Speak it the same way. Pass the phone.", color = Soft, fontSize = 16.sp)
        if (update != Update.None) {
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card)
                    .border(1.dp, Orange, RoundedCornerShape(16.dp)).padding(16.dp),
            ) {
                Text(
                    when (update) {
                        is Update.Downloading -> "Downloading the new version… ${update.percent}%"
                        Update.Failed -> "The new version could not be installed. Check the internet and try again."
                        else -> "A new version of Shadow Play is ready."
                    },
                    color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                )
                if (update !is Update.Downloading) {
                    Spacer(Modifier.height(12.dp))
                    MainButton(if (update == Update.Failed) "Try again" else "Update now") { onUpdate() }
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        Label("How many players?")
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton("−", enabled = names.size > 1) { names.removeAt(names.size - 1) }
            Text("${names.size}", Modifier.width(64.dp), color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            RoundButton("+", enabled = names.size < 8) { names.add("") }
        }
        Spacer(Modifier.height(12.dp))
        names.forEachIndexed { i, name ->
            OutlinedTextField(
                value = name,
                onValueChange = { names[i] = it.take(16) },
                placeholder = { Text("Player ${i + 1}") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(20.dp))

        Label("Which films and series?")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(16.dp))
                .clickable(onClick = onTitles).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(titlesLabel, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("$bundledCount scenes", color = Soft, fontSize = 14.sp)
            }
            Text("Choose", color = Orange, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(20.dp))

        Label("How many clips?")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3, 5, 8, 12).forEach { n -> Chip("$n", selected = clipCount == n) { clipCount = n } }
        }
        if (myCount > 0) {
            Spacer(Modifier.height(20.dp))
            Label("Which clips?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("All ${bundledCount + myCount}", selected = !onlyMine) { onlyMine = false }
                Chip("Only my $myCount", selected = onlyMine) { onlyMine = true }
            }
        }
        Spacer(Modifier.height(28.dp))
        MainButton("Start") { onStart(clipCount, onlyMine && myCount > 0) }
        Spacer(Modifier.height(12.dp))
        SecondButton("Add your own YouTube clips") { onMyClips() }
        Spacer(Modifier.height(20.dp))
        Text(
            "Scenes play from YouTube, so the game needs internet. Version ${BuildConfig.VERSION_NAME}.",
            color = Soft, fontSize = 13.sp,
        )
    }
}

// ---------- Play ----------

private sealed interface Phase {
    data object Watch : Phase
    data object Ready : Phase
    data object Listening : Phase
    /** The clip plays with no sound and the player speaks the lines over it. */
    data object Acting : Phase
    data class Stars(val why: String) : Phase
    data class Result(val percent: Int, val score: ShadowScore?, val heard: String?) : Phase
}

@Composable
private fun PlayScreen(game: Game, onTurn: (Int) -> Unit, onSkipClip: () -> Unit, onQuit: () -> Unit) {
    val context = LocalContext.current
    val clip = game.clip
    val player = remember { ClipPlayer() }
    val listener = remember { Listener(context.applicationContext) }
    DisposableEffect(Unit) { onDispose { listener.cancel() } }

    // A new turn starts from "watch the clip" again.
    var phase by remember(game.turns.size) { mutableStateOf<Phase>(Phase.Watch) }
    var playing by remember(game.turns.size) { mutableStateOf(false) }
    var playError by remember(game.turns.size) { mutableStateOf(false) }
    // False during the short silent lead-in before the scene itself begins.
    var live by remember(game.turns.size) { mutableStateOf(false) }
    // The words of a movie scene come from YouTube's subtitles while it is on screen; null while they load.
    var script by remember(clip.id) { mutableStateOf<String?>(if (clip.text.isBlank()) null else "") }
    LaunchedEffect(clip.id) { if (clip.text.isBlank()) script = Script.of(clip) }

    fun play() {
        playError = false
        playing = true
        live = false
        player.play(clip.videoId, clip.startMs, clip.endMs)
    }

    // Clips with no saved words (the movie scenes): the player speaks over the silent clip, then the others judge.
    fun act() {
        playError = false
        playing = true
        live = false
        phase = Phase.Acting
        player.play(clip.videoId, clip.startMs, clip.endMs, muted = true)
    }

    fun listen() {
        player.stop()
        playing = false
        phase = Phase.Listening
        listener.listen { heard ->
            phase = when {
                heard == null -> Phase.Stars("The phone could not listen this time.")
                else -> Scoring.score(clip.text, heard).let { Phase.Result(it.percent, it, heard) }
            }
        }
    }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else phase = Phase.Stars("The microphone is off, so the other players judge.")
    }

    fun speak() {
        when {
            clip.text.isBlank() -> { player.stop(); playing = false; phase = Phase.Stars("This clip has no words saved, so the other players judge.") }
            !listener.available -> phase = Phase.Stars("This phone has no speech recognition, so the other players judge.")
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> listen()
            else -> askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Clip ${game.clipIndex + 1} of ${game.clips.size}", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(clip.film, color = Soft, fontSize = 14.sp)
            }
            Text("Quit", color = Soft, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onQuit).padding(8.dp))
        }

        YouTubeClipPlayer(
            player = player,
            onStarted = { live = true },
            onEnded = {
                playing = false
                if (phase == Phase.Watch) phase = Phase.Ready
                if (phase == Phase.Acting) phase = Phase.Stars("")
            },
            onError = { playing = false; playError = true; if (phase == Phase.Acting) phase = Phase.Ready },
        )

        Column(Modifier.padding(20.dp)) {
            if (clip.text.isNotBlank()) {
                val result = phase as? Phase.Result
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(16.dp)) {
                    if (result?.score != null) {
                        Text(buildAnnotatedString {
                            result.score.words.forEach { (word, said) ->
                                withStyle(SpanStyle(color = if (said) Green else Missed, fontWeight = FontWeight.Bold)) { append(word) }
                                append(" ")
                            }
                        }, fontSize = 22.sp, lineHeight = 30.sp)
                    } else {
                        Text(clip.text, color = Ink, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(16.dp))
            } else if (script != "") {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(16.dp)) {
                    val words = script
                    if (words == null) Text("Getting the words…", color = Soft, fontSize = 16.sp)
                    else Text(words, color = Ink, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
            }

            Text("${game.player}'s turn", color = Orange, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))

            when (val p = phase) {
                Phase.Watch, Phase.Ready -> {
                    if (playError) {
                        Text("This clip did not play. Check the internet and try again.", color = Missed, fontSize = 16.sp)
                        Spacer(Modifier.height(12.dp))
                        MainButton("Try again") { play() }
                        Spacer(Modifier.height(12.dp))
                        SecondButton("Skip this clip") { onSkipClip() }
                    } else if (p == Phase.Watch) {
                        Text(if (clip.text.isBlank()) "Watch the scene and listen to how the lines are said." else "Watch the clip and listen to how the line is said.", color = Soft, fontSize = 16.sp)
                        Spacer(Modifier.height(12.dp))
                        MainButton(if (!playing) "Play the clip" else if (live) "Playing…" else "Get ready…", enabled = !playing) { play() }
                    } else if (clip.text.isBlank()) {
                        Text(
                            "Play it as many times as you need and say the lines along with it. " +
                                "When you are ready, the clip plays with no sound and you are the voice.",
                            color = Soft, fontSize = 16.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        MainButton("I'm ready: play it silent", enabled = !playing) { act() }
                        Spacer(Modifier.height(12.dp))
                        SecondButton(if (playing) "Playing…" else "Play the clip again", enabled = !playing) { play() }
                    } else {
                        Text("Now say the line the same way: same speed, same feeling.", color = Soft, fontSize = 16.sp)
                        Spacer(Modifier.height(12.dp))
                        MainButton("Speak now") { speak() }
                        Spacer(Modifier.height(12.dp))
                        SecondButton(if (playing) "Playing…" else "Play the clip again", enabled = !playing) { play() }
                    }
                }
                Phase.Acting -> {
                    Text(if (live) "Speak now. You are the voice of this scene." else "Get ready…", color = if (live) Orange else Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("Follow the subtitles on the video and match the speed.", color = Soft, fontSize = 16.sp)
                }
                Phase.Listening -> {
                    Text("Listening… say the line now.", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                is Phase.Stars -> {
                    if (p.why.isNotEmpty()) {
                        Text(p.why, color = Soft, fontSize = 16.sp)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        when {
                            p.why.isNotEmpty() -> "${game.player} says the line out loud. Other players, how close was it?"
                            game.players.size == 1 -> "How close were you to the scene?"
                            else -> "Other players, how close was ${game.player} to the scene?"
                        },
                        color = Ink, fontSize = 16.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..5).forEach { n -> RoundButton("$n") { phase = Phase.Result(Scoring.fromStars(n), null, null) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("1 is far from the clip, 5 is just like it.", color = Soft, fontSize = 14.sp)
                    if (clip.text.isBlank()) {
                        Spacer(Modifier.height(16.dp))
                        SecondButton("Act it again") { act() }
                    }
                    if (clip.text.isNotBlank() && listener.available) {
                        Spacer(Modifier.height(16.dp))
                        SecondButton("Let the phone listen again") { speak() }
                    }
                }
                is Phase.Result -> {
                    Text("${p.percent} points", color = Ink, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                    if (p.heard != null) {
                        Text(
                            if (p.heard.isBlank()) "The phone did not hear any words." else "The phone heard: ${p.heard}",
                            color = Soft, fontSize = 16.sp,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    val after = game.record(p.percent)
                    val label = when {
                        after.finished -> "See the scores"
                        after.playerIndex == 0 -> "Next clip: pass to ${after.player}"
                        else -> "Pass the phone to ${after.player}"
                    }
                    MainButton(label) { onTurn(p.percent) }
                }
            }
        }
    }
}

// ---------- Scores ----------

@Composable
private fun ScoresScreen(game: Game, onAgain: () -> Unit, onHome: () -> Unit) {
    val board = game.scoreboard()
    val best = board.firstOrNull()?.second ?: 0
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("Scores", color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text("Out of ${game.clips.size * 100} points", color = Soft, fontSize = 16.sp)
        Spacer(Modifier.height(20.dp))
        board.forEachIndexed { i, (name, points) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Card)
                    .border(1.dp, if (points == best) Orange else Line, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.width(32.dp), color = Soft, fontSize = 20.sp)
                Text(name, Modifier.weight(1f), color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("$points", color = if (points == best) Orange else Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(28.dp))
        MainButton("Play again with new clips") { onAgain() }
        Spacer(Modifier.height(12.dp))
        SecondButton("Change players") { onHome() }
    }
}

// ---------- Films and series ----------

@Composable
private fun TitlesScreen(
    titles: List<Pair<String, Int>>,
    chosen: Set<String>,
    onChange: (Set<String>) -> Unit,
    onBack: () -> Unit,
) {
    val scenes = if (chosen.isEmpty()) titles.sumOf { it.second } else titles.filter { it.first in chosen }.sumOf { it.second }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(12.dp))
            Text("Films and series", color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text("Tap the ones the players have watched. Choose none to play them all.", color = Soft, fontSize = 16.sp)
            Spacer(Modifier.height(12.dp))
            titles.forEach { (name, count) ->
                val on = name in chosen
                key(name) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Card)
                            .border(1.5.dp, if (on) Orange else Line, RoundedCornerShape(16.dp))
                            .clickable { onChange(if (on) chosen - name else chosen + name) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(if (count == 1) "1 scene" else "$count scenes", color = Soft, fontSize = 13.sp)
                        }
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(if (on) Orange else Cream).border(1.5.dp, if (on) Orange else Line, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Text("✓", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Column(Modifier.padding(20.dp)) {
            MainButton(
                when (chosen.size) {
                    0 -> "Play all $scenes scenes"
                    1 -> "Play ${chosen.first()}: $scenes scenes"
                    else -> "Play ${chosen.size} chosen: $scenes scenes"
                },
            ) { onBack() }
            if (chosen.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                SecondButton("Clear my choice") { onChange(emptySet()) }
            }
        }
    }
}

// ---------- My clips ----------

@Composable
private fun MyClipsScreen(
    clips: List<Clip>,
    onAdd: (videoId: String, startMs: Long, endMs: Long, text: String, film: String) -> Unit,
    onRemove: (String) -> Unit,
    onBack: () -> Unit,
) {
    var link by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var film by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("‹ Back", color = Soft, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onBack).padding(vertical = 8.dp))
        Text("Your clips", color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text("Add any movie scene from YouTube. Pick 2 to 3 sentences, about 8 to 15 seconds long.", color = Soft, fontSize = 16.sp)
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(link, { link = it }, label = { Text("YouTube link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(start, { start = it }, label = { Text("Starts at") }, placeholder = { Text("1:15") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(end, { end = it }, label = { Text("Ends at") }, placeholder = { Text("1:21") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(text, { text = it }, label = { Text("The words spoken (optional)") }, modifier = Modifier.fillMaxWidth())
        Text("With the words, the phone listens and gives the points. Without them, the player speaks over the silent clip and the others give 1 to 5.", color = Soft, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(film, { film = it.take(40) }, label = { Text("Movie name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        problem?.let { Spacer(Modifier.height(8.dp)); Text(it, color = Missed, fontSize = 15.sp) }
        Spacer(Modifier.height(16.dp))
        MainButton("Save this clip") {
            val id = YouTubeLink.videoId(link)
            val s = YouTubeLink.timeMs(start)
            val e = YouTubeLink.timeMs(end)
            problem = when {
                id == null -> "That does not look like a YouTube link."
                s == null || e == null -> "Write the times like 1:15 or 75."
                e <= s -> "The end time must be after the start time."
                e - s > 30_000 -> "Keep the clip under 30 seconds, so it is easy to shadow."
                else -> null
            }
            if (problem == null) {
                onAdd(id!!, s!!, e!!, text, film)
                link = ""; start = ""; end = ""; text = ""
            }
        }

        if (clips.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            Label("Saved on this phone")
            clips.forEach { c ->
                key(c.id) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Card)
                            .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(c.text.ifBlank { "No words saved" }, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("${c.film} · ${clock(c.startMs)} to ${clock(c.endMs)}", color = Soft, fontSize = 13.sp)
                        }
                        Text("Remove", color = Missed, fontSize = 14.sp, modifier = Modifier.clickable { onRemove(c.id) }.padding(8.dp))
                    }
                }
            }
        }
    }
}

private fun clock(ms: Long): String = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

// ---------- Small parts ----------

@Composable
private fun Label(text: String) {
    Text(text, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (enabled) Orange else Line)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) Color.White else Soft, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun SecondButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.5.dp, if (enabled) Orange else Line, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) Orange else Soft, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun RoundButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(if (enabled) Orange else Line).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) Color.White else Soft, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(24.dp)).background(if (selected) Orange else Card)
            .border(1.dp, if (selected) Orange else Line, RoundedCornerShape(24.dp)).clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(text, color = if (selected) Color.White else Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}
