package com.personal.purestatus

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File

private val Bg = Color(0xFF0B0B0D)
private val Card = Color(0xFF16161A)
private val Accent = Color(0xFFC2304F)
private val Muted = Color(0xFF9A9AA3)
private val Line = Color(0xFF2E2E36)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Card)) { App() } }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Pick a video or photo to get started") }
    var progress by remember { mutableStateOf(0f) }
    var results by remember { mutableStateOf<List<File>>(emptyList()) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val video = ctx.contentResolver.getType(uri)?.startsWith("video") == true
        busy = true; results = emptyList(); progress = 0f; status = "Working…"
        scope.launch {
            try {
                results = if (video) Processor.video(ctx, uri) { p, s -> progress = p; status = s }
                else listOf(Processor.image(ctx, uri))
                status = if (results.size > 1) "Ready: ${results.size} parts" else "Ready to share"
            } catch (e: Exception) { status = "Failed: ${e.message}" }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(320.dp)) {
            Image(painterResource(R.drawable.hero), null, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Bg)))
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 24.dp, vertical = 8.dp)) {
                Text("PureStatus", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                Text("Status uploads without the blur", color = Muted, fontSize = 15.sp)
            }
        }
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                enabled = !busy, shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Choose video or photo", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Surface(color = Card, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(status, color = Color.White, fontSize = 15.sp)
                    if (busy) LinearProgressIndicator(progress = { progress }, color = Accent, trackColor = Line,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)))
                }
            }
            if (results.isNotEmpty()) {
                Surface(color = Card, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        results.forEachIndexed { i, f ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (f.extension == "jpg") "Photo" else "Part ${i + 1}", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text("%.1f MB".format(f.length() / 1048576.0), color = Muted, fontSize = 13.sp)
                                }
                                TextButton(onClick = { Processor.share(ctx, listOf(f)) }) { Text("Share", color = Accent) }
                            }
                            if (i < results.lastIndex) HorizontalDivider(color = Line)
                        }
                    }
                }
                Button(onClick = { Processor.share(ctx, results) }, shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text("Share to WhatsApp" + if (results.size > 1) " (all)" else "", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
                OutlinedButton(onClick = {
                    Processor.save(ctx, results); Toast.makeText(ctx, "Saved to gallery", Toast.LENGTH_SHORT).show()
                }, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, Line),
                    modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Save to gallery", color = Color.White) }
            }
        }
    }
}
