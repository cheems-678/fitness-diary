package cn.wangguanwen.fitnessdiary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangguanwen.fitnessdiary.data.DiaryEntry
import cn.wangguanwen.fitnessdiary.data.DiaryPhoto
import cn.wangguanwen.fitnessdiary.data.EntryWithPhotos
import cn.wangguanwen.fitnessdiary.data.WeightFormat
import coil.compose.AsyncImage
import java.io.File

@Composable
internal fun ChartExplorer(
    entries: List<DiaryEntry>, view: ChartView, onViewChange: ((ChartView) -> ChartView) -> Unit,
    recordDate: String?, record: EntryWithPhotos?, loading: Boolean, loadError: String?,
    onRetry: () -> Unit, onBack: () -> Unit, onOpenRecord: (String) -> Unit,
    onEdit: (String) -> Unit, photoFile: (DiaryPhoto) -> File, onPhoto: (EntryWithPhotos, Int) -> Unit,
) {
    val showingPlot = loadError == null && !loading && recordDate == null
    GlassBackdropHost(scene = 0, modifier = Modifier.fillMaxSize().background(Paper)) {
        SketchBackground(0)
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(
                horizontal = if (showingPlot) 6.dp else 16.dp,
                vertical = if (showingPlot) 4.dp else 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (showingPlot) 0.dp else 6.dp),
        ) {
            if (!showingPlot) {
                LiquidGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    tone = GlassTone.Panel,
                    cornerRadius = 12.dp,
                    refractionDp = 8.dp,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LiquidGlassIconButton(onClick = onBack, tone = GlassTone.Clear, size = 38.dp) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", modifier = Modifier.size(20.dp))
                        }
                        Text(if (recordDate == null) "体重曲线" else "记录详情", Modifier.weight(1f),
                            color = Ink, style = MaterialTheme.typography.titleLarge)
                        if (record != null) LiquidGlassButton(onClick = { onEdit(record.entry.date) }, tone = GlassTone.Primary, compact = true) { Text("编辑") }
                    }
                }
            }
            when {
                loadError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SketchCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(loadError)
                            LiquidGlassButton(onClick = onRetry, tone = GlassTone.Primary, compact = true) { Text("重新读取") }
                        }
                    }
                }
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                recordDate == null -> WeightChart(entries, view, onViewChange,
                    expanded = true, onExpand = {}, onOpenRecord = onOpenRecord, onBack = onBack,
                    modifier = Modifier.weight(1f))
                record == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SketchCard { Text("这一天的记录已不存在", Modifier.padding(20.dp)) }
                }
                else -> DailyRecordDetails(record, photoFile) { index -> onPhoto(record, index) }
            }
        }
    }
}

@Composable
private fun DailyRecordDetails(record: EntryWithPhotos, photoFile: (DiaryPhoto) -> File, onPhoto: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SketchCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(record.entry.date, color = Muted, fontSize = 14.sp)
                    record.entry.weightHundredths?.let { Text("${WeightFormat.display(it)} kg", color = Ink, fontSize = 28.sp) }
                    if (record.entry.note.isNotBlank()) {
                        Text("当日感想", fontFamily = Handwriting, color = Ink, fontSize = 18.sp)
                        Text(record.entry.note, color = Ink, lineHeight = 23.sp)
                    }
                }
            }
        }
        if (record.photos.isNotEmpty()) item {
            SketchCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("身材照片", fontFamily = Handwriting, color = Ink, fontSize = 18.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(record.orderedPhotos, key = { _, photo -> photo.id }) { index, photo ->
                            AsyncImage(model = photoFile(photo), contentDescription = "第 ${index + 1} 张照片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(90.dp).clip(PanelShape).clickable { onPhoto(index) })
                        }
                    }
                }
            }
        }
    }
}
