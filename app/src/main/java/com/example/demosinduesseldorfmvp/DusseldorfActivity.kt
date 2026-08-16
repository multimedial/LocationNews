package com.example.demosinduesseldorfmvp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.ktor.client.*
import io.ktor.client.engine.android.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

enum class SortMode { NEWEST, OLDEST, PROVIDER }

class DusseldorfActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Box(modifier = Modifier.fillMaxSize().background(Color(0xFFF5F5F5))) {
                DusseldorfLiveNewsApp()
            }
        }
    }
}

data class LiveItem(
    val title: String,
    val src: String,
    val date: String,
    val desc: String,
    val fullDesc: String,
    val imageUrl: String?,
    val timestamp: Long
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DusseldorfLiveNewsApp() {
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var uiError by remember { mutableStateOf<String?>(null) }
    var newsList by remember { mutableStateOf(listOf<LiveItem>()) }
    var rawNewsList by remember { mutableStateOf(listOf<LiveItem>()) }
    var selectedItem by remember { mutableStateOf<LiveItem?>(null) }
    var lastUpdateTime by remember { mutableStateOf("--:-- Uhr") }
    var currentSortMode by remember { mutableStateOf(SortMode.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val pullToRefreshState = rememberPullToRefreshState()

    val feedSources = listOf(
        Pair("Polizei Düsseldorf", "https://www.presseportal.de/rss/dienststelle_13248.rss2"),
        Pair("Feuerwehr Düsseldorf", "https://www.presseportal.de/rss/dienststelle_65175.rss2"),
        Pair("Flughafen Düsseldorf", "https://www.presseportal.de/rss/dienststelle_870.rss2"),
        Pair("Verkehr & Rheinbahn", "https://www.radioduesseldorf.de/extern/verkehr-100.rss"),
        Pair("Ddorf-Aktuell", "https://www.ddorf-aktuell.de/feed/"),
        Pair("Mr. Düsseldorf", "https://mrduesseldorf.de/feed/")
    )

    val applySort: (List<LiveItem>, SortMode) -> List<LiveItem> = { list, mode ->
        when (mode) {
            SortMode.NEWEST -> list.sortedByDescending { it.timestamp }
            SortMode.OLDEST -> list.sortedBy { it.timestamp }
            SortMode.PROVIDER -> list.sortedBy { it.src }
        }
    }

    LaunchedEffect(currentSortMode) {
        if (rawNewsList.isNotEmpty()) {
            newsList = applySort(rawNewsList, currentSortMode)
        }
    }

    val parseDateToMillis: (String) -> Long = { dateStr ->
        if (dateStr.isBlank()) 0L else {
            val formats = arrayOf(
                SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
                SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.ENGLISH),
                SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss", Locale.ENGLISH),
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ENGLISH),
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ENGLISH),
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ENGLISH),
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH)
            )
            var millis = 0L
            val cleanedDateStr = dateStr.trim()
            for (format in formats) {
                try {
                    format.isLenient = true
                    val parsedDate = format.parse(cleanedDateStr)
                    if (parsedDate != null) {
                        millis = parsedDate.time
                        break
                    }
                } catch (_: Exception) {}
            }
            millis
        }
    }

    val loadData: (Boolean) -> Unit = { isRefresh ->
        if (isRefresh) isRefreshing = true else isLoading = true
        uiError = null
        coroutineScope.launch {
            try {
                val tempNewsList = mutableListOf<LiveItem>()
                val client = HttpClient(Android)

                for ((sourceName, feedUrl) in feedSources) {
                    try {
                        val response = withContext(Dispatchers.IO) {
                            client.get(feedUrl) {
                                header("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36")
                            }.bodyAsText()
                        }

                        val xmlItems = when {
                            response.contains("<item>") -> response.split("<item>")
                            response.contains("<entry>") -> response.split("<entry>")
                            else -> emptyList()
                        }

                        val limit = if (xmlItems.size > 5) 5 else xmlItems.size
                        for (i in 1 until limit) {
                            val xml = xmlItems[i]

                            val title = xml.substringAfter("<title>").substringBefore("</title>")
                                .replace("<![CDATA[", "").replace("]]>", "")
                                .replace(Regex("<[^>]*>"), "")
                                .replace(Regex("^(POL-D|FW-D):\\s*"), "")
                                .trim()

                            var imageUrl: String? = null
                            when {
                                xml.contains("enclosure") && xml.contains("url=\"") -> {
                                    imageUrl = xml.substringAfter("enclosure").substringAfter("url=\"").substringBefore("\"")
                                }
                                xml.contains("media:content") && xml.contains("url=\"") -> {
                                    imageUrl = xml.substringAfter("media:content").substringAfter("url=\"").substringBefore("\"")
                                }
                                xml.contains("<img") && xml.contains("src=\"") -> {
                                    imageUrl = xml.substringAfter("<img").substringAfter("src=\"").substringBefore("\"")
                                }
                            }

                            var rawContent = ""
                            if (xml.contains("<content:encoded>")) {
                                rawContent = xml.substringAfter("<content:encoded>").substringBefore("</content:encoded>")
                            }
                            if (rawContent.isBlank() || rawContent.length < 20) {
                                rawContent = xml.substringAfter("<description>").substringBefore("</description>")
                            }
                            if (rawContent.isBlank() || rawContent.length < 20) {
                                rawContent = xml.substringAfter("<summary>").substringBefore("</summary>")
                            }

                            val cleanText = rawContent
                                .replace("<![CDATA[", "").replace("]]>", "")
                                .replace(Regex("(?i)<br\\s*/*>"), "\n")
                                .replace(Regex("(?i)</p>"), "\n\n")
                                .replace(Regex("<[^>]*>"), "")
                                .replace("&nbsp;", " ")
                                .replace("&auml;", "ä").replace("&ouml;", "ö").replace("&uuml;", "ü")
                                .replace("&Auml;", "Ä").replace("&Ouml;", "Ö").replace("&Uuml;", "Ü")
                                .replace("&szlig;", "ß").replace("&amp;", "&")
                                .trim()

                            val fullDesc = if (cleanText.isNotBlank()) cleanText else "Keine Details verfügbar."

                            val truncatedDesc = if (cleanText.length > 110) {
                                cleanText.substring(0, 110).trimEnd().removeSuffix(".") + "..."
                            } else if (cleanText.isNotBlank()) {
                                if (!cleanText.endsWith("...")) cleanText.removeSuffix(".") + "..." else cleanText
                            } else {
                                "Keine Vorschau verfügbar..."
                            }

                            val pubDate = when {
                                xml.contains("<pubDate>") -> xml.substringAfter("<pubDate>").substringBefore("</pubDate>")
                                xml.contains("<updated>") -> xml.substringAfter("<updated>").substringBefore("</updated>")
                                else -> ""
                            }

                            val timestamp = parseDateToMillis(pubDate)
                            val timeOnly = if (pubDate.contains(":")) {
                                pubDate.substringAfter(" ").substringBeforeLast(":").trim() + " Uhr"
                            } else {
                                "Aktuell"
                            }

                            if (title.isNotBlank() && !title.contains("<")) {
                                tempNewsList.add(LiveItem(title, sourceName, timeOnly, truncatedDesc, fullDesc, imageUrl, timestamp))
                            }
                        }
                    } catch (_: Exception) {}
                }
                client.close()

                rawNewsList = tempNewsList
                newsList = applySort(tempNewsList, currentSortMode)

                val sdf = SimpleDateFormat("HH:mm", Locale.GERMAN)
                lastUpdateTime = "${sdf.format(Date())} Uhr"
            } catch (e: Exception) {
                uiError = "Fehler beim Laden der Meldungen."
            } finally {
                isLoading = false
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(Unit) { loadData(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFE1001A))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectedItem != null) {
                    TextButton(onClick = { selectedItem = null }) {
                        Text("← Zurück", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                } else {
                    AsyncImage(
                        model = R.drawable.wappen_duesseldorf,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(Color.White).padding(4.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = if (selectedItem == null) "Düsseldorf Live-Ticker" else "Meldung",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            if (selectedItem == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = Color(0x33FFFFFF),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "Stand: $lastUpdateTime",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Box {
                        IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Sort, "Sortieren", tint = Color.White)
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            DropdownMenuItem(text = { Text("Neueste zuerst") }, onClick = { currentSortMode = SortMode.NEWEST; showSortMenu = false })
                            DropdownMenuItem(text = { Text("Älteste zuerst") }, onClick = { currentSortMode = SortMode.OLDEST; showSortMenu = false })
                            DropdownMenuItem(text = { Text("Nach Anbieter") }, onClick = { currentSortMode = SortMode.PROVIDER; showSortMenu = false })
                        }
                    }
                }
            }
        }

        if (selectedItem != null) {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).background(Color.White).padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = selectedItem!!.src, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0B3C5D))
                    Text(text = selectedItem!!.date, fontSize = 12.sp, color = Color.Gray)
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(selectedItem!!.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                Spacer(modifier = Modifier.height(16.dp))

                AsyncImage(
                    model = selectedItem!!.imageUrl ?: R.drawable.wappen_duesseldorf,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFF0F0F0)),
                    contentScale = ContentScale.Crop
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(text = selectedItem!!.fullDesc, fontSize = 14.sp, color = Color.DarkGray, lineHeight = 22.sp)
            }
        } else {
            if (isLoading) Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color(0xFFE1001A)) }
            else if (uiError != null) {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = uiError!!, color = Color.Red, fontSize = 14.sp, textAlign = TextAlign.Center)
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { loadData(false) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1001A))) {
                            Text("Erneut versuchen", color = Color.White)
                        }
                    }
                }
            } else {
                PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = { loadData(true) }, state = pullToRefreshState) {
                    LazyColumn(contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(newsList) { item ->
                            Card(modifier = Modifier.fillMaxWidth().clickable { selectedItem = item }, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
                                    AsyncImage(
                                        model = item.imageUrl ?: R.drawable.wappen_duesseldorf,
                                        contentDescription = null,
                                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFF5F5F5)),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(item.src, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0B3C5D))
                                            Text(item.date, fontSize = 10.sp, color = Color.Gray)
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(item.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 2, color = Color.Black)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(item.desc, fontSize = 11.sp, color = Color.DarkGray, maxLines = 2)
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