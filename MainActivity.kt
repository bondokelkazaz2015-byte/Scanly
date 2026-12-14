package com.scanly.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private val Ink = Color(0xFF10233F)
private val Teal = Color(0xFF13BFCB)
private val PageBg = Color(0xFFF4F7FB)
private val Muted = Color(0xFF77859A)

private data class PdfDoc(
    val uri: Uri,
    val name: String,
    val size: Long,
    val modified: Long
)

private enum class PdfQuality(val title: String, val maxEdge: Int, val jpegQuality: Int) {
    SMALL("صغير", 1400, 66),
    BALANCED("متوازن", 1900, 78),
    HIGH("أعلى جودة", 2400, 90)
}

class MainActivity : ComponentActivity() {
    private var documents by mutableStateOf<List<PdfDoc>>(emptyList())
    private var busy by mutableStateOf(false)
    private var busyMessage by mutableStateOf("")
    private var pickedImages by mutableStateOf<List<Uri>>(emptyList())

    private val imagePicker = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        if (uris.isNotEmpty()) pickedImages = uris
    }

    private val scannerLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pdfUri = scanResult?.pdf?.uri
            if (pdfUri != null) saveScannedPdf(pdfUri)
            else toast("لم يتم استلام ملف PDF من الماسح")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AndroidColor.rgb(244, 247, 251)
        window.navigationBarColor = AndroidColor.rgb(244, 247, 251)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        refreshDocuments()
        setContent {
            ScanlyTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ScanlyHome(
                        documents = documents,
                        busy = busy,
                        busyMessage = busyMessage,
                        pickedImages = pickedImages,
                        onScan = ::startScanner,
                        onPickImages = {
                            imagePicker.launch(
                                androidx.activity.result.PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        },
                        onClearPicked = { pickedImages = emptyList() },
                        onRemovePicked = { index -> pickedImages = pickedImages.filterIndexed { i, _ -> i != index } },
                        onMovePicked = { index, delta ->
                            val target = index + delta
                            if (target in pickedImages.indices) {
                                val updated = pickedImages.toMutableList()
                                val item = updated.removeAt(index)
                                updated.add(target, item)
                                pickedImages = updated
                            }
                        },
                        onCreatePdf = { name, quality -> createPdfFromGallery(name, quality) },
                        onOpen = ::openPdf,
                        onShare = ::sharePdf,
                        onDelete = ::deletePdf
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDocuments()
    }

    private fun startScanner() {
        if (busy) return
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(this)
            .addOnSuccessListener { sender ->
                scannerLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
            .addOnFailureListener { _ ->
                toast("تعذر تشغيل الماسح. تأكد من تحديث خدمات Google Play")
            }
    }

    private fun createPdfFromGallery(name: String, quality: PdfQuality) {
        val uris = pickedImages.toList()
        if (uris.isEmpty() || busy) return
        busy = true
        busyMessage = "جارٍ تجهيز الصور وإنشاء ملف PDF…"
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    createPdfFromImages(uris, name, quality)
                }
                pickedImages = emptyList()
                refreshDocuments()
                toast("تم حفظ الملف بنجاح في Download/Scanly")
            } catch (e: Exception) {
                toast("لم نتمكن من إنشاء الملف: ${e.localizedMessage ?: "خطأ غير معروف"}")
            } finally {
                busy = false
                busyMessage = ""
            }
        }
    }

    private fun saveScannedPdf(sourceUri: Uri) {
        if (busy) return
        busy = true
        busyMessage = "جارٍ حفظ المستند الممسوح…"
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { copyPdfToDownloads(sourceUri, makePdfName("مستند ممسوح")) }
                refreshDocuments()
                toast("تم حفظ المستند في Download/Scanly")
            } catch (e: Exception) {
                toast("تعذر حفظ الملف: ${e.localizedMessage ?: "خطأ غير معروف"}")
            } finally {
                busy = false
                busyMessage = ""
            }
        }
    }

    private fun refreshDocuments() {
        lifecycleScope.launch(Dispatchers.IO) {
            val found = querySavedPdfs()
            withContext(Dispatchers.Main) { documents = found }
        }
    }

    private fun querySavedPdfs(): List<PdfDoc> {
        val result = mutableListOf<PdfDoc>()
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.DATE_MODIFIED
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.MIME_TYPE} = ?"
        val args = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/Scanly/", "application/pdf")
        contentResolver.query(
            collection, projection, selection, args,
            "${MediaStore.Downloads.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_MODIFIED)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                result += PdfDoc(
                    ContentUris.withAppendedId(collection, id),
                    cursor.getString(nameCol) ?: "مستند.pdf",
                    cursor.getLong(sizeCol),
                    cursor.getLong(dateCol)
                )
            }
        }
        return result
    }

    private fun createPdfFromImages(uris: List<Uri>, rawName: String, quality: PdfQuality): Uri {
        val fileName = makePdfName(rawName)
        val outputUri = insertPendingPdf(fileName)
        val pdf = PdfDocument()
        try {
            uris.forEachIndexed { index, uri ->
                val bitmap = decodeAndCompressImage(uri, quality)
                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, index + 1).create()
                    val page = pdf.startPage(pageInfo)
                    page.canvas.drawColor(AndroidColor.WHITE)
                    val margin = 18f
                    val available = RectF(margin, margin, 595f - margin, 842f - margin)
                    val ratio = min(
                        available.width() / bitmap.width.toFloat(),
                        available.height() / bitmap.height.toFloat()
                    )
                    val drawWidth = bitmap.width * ratio
                    val drawHeight = bitmap.height * ratio
                    val left = (595f - drawWidth) / 2f
                    val top = (842f - drawHeight) / 2f
                    val dst = RectF(left, top, left + drawWidth, top + drawHeight)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    page.canvas.drawBitmap(bitmap, null, dst, paint)
                    pdf.finishPage(page)
                } finally {
                    bitmap.recycle()
                }
            }
            contentResolver.openOutputStream(outputUri, "w")?.use { stream -> pdf.writeTo(stream) }
                ?: throw FileNotFoundException("تعذر فتح ملف الحفظ")
            publishPdf(outputUri)
            return outputUri
        } catch (e: Exception) {
            contentResolver.delete(outputUri, null, null)
            throw e
        } finally {
            pdf.close()
        }
    }

    private fun decodeAndCompressImage(uri: Uri, quality: PdfQuality): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw FileNotFoundException("تعذر قراءة إحدى الصور")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("صورة غير صالحة")
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > quality.maxEdge * 2) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw FileNotFoundException("تعذر تحميل الصورة")

        // Apply the common EXIF rotations so phone photos appear upright in the PDF.
        try {
            val orientation = contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                ?: ExifInterface.ORIENTATION_NORMAL
            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees != 0f) {
                val matrix = Matrix().apply { postRotate(degrees) }
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated !== bitmap) {
                    bitmap.recycle()
                    bitmap = rotated
                }
            }
        } catch (_: Exception) {
            // Keep the decoded image if EXIF metadata is unavailable.
        }

        val scale = min(1f, quality.maxEdge.toFloat() / max(bitmap.width, bitmap.height).toFloat())
        if (scale < 1f) {
            val resized = Bitmap.createScaledBitmap(
                bitmap,
                max(1, (bitmap.width * scale).toInt()),
                max(1, (bitmap.height * scale).toInt()),
                true
            )
            if (resized !== bitmap) {
                bitmap.recycle()
                bitmap = resized
            }
        }
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, bytes)
        val compressed = BitmapFactory.decodeByteArray(bytes.toByteArray(), 0, bytes.size())
        bitmap.recycle()
        return compressed ?: throw IllegalStateException("تعذر ضغط الصورة")
    }

    private fun copyPdfToDownloads(sourceUri: Uri, fileName: String): Uri {
        val outputUri = insertPendingPdf(fileName)
        try {
            contentResolver.openInputStream(sourceUri)?.use { input ->
                contentResolver.openOutputStream(outputUri, "w")?.use { output -> input.copyTo(output) }
                    ?: throw FileNotFoundException("تعذر إنشاء الملف")
            } ?: throw FileNotFoundException("تعذر قراءة ملف PDF")
            publishPdf(outputUri)
            return outputUri
        } catch (e: Exception) {
            contentResolver.delete(outputUri, null, null)
            throw e
        }
    }

    private fun insertPendingPdf(fileName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Scanly/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("تعذر إنشاء ملف في مجلد التنزيلات")
    }

    private fun publishPdf(uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        contentResolver.update(uri, values, null, null)
    }

    private fun makePdfName(raw: String): String {
        val cleaned = raw.trim()
            .removeSuffix(".pdf")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .take(55)
            .ifBlank { "مستند" }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "${cleaned}_$stamp.pdf"
    }

    private fun openPdf(doc: PdfDoc) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(doc.uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "فتح ملف PDF"))
        } catch (_: Exception) {
            toast("لا يوجد تطبيق لفتح ملفات PDF على الجهاز")
        }
    }

    private fun sharePdf(doc: PdfDoc) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, doc.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newUri(contentResolver, doc.name, doc.uri)
            }
            startActivity(Intent.createChooser(send, "مشاركة المستند"))
        } catch (_: Exception) {
            toast("تعذرت مشاركة الملف")
        }
    }

    private fun deletePdf(doc: PdfDoc) {
        try {
            contentResolver.delete(doc.uri, null, null)
            refreshDocuments()
            toast("تم حذف الملف")
        } catch (_: Exception) {
            toast("تعذر حذف الملف")
        }
    }

    private fun toast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }
}

@Composable
private fun ScanlyTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Ink,
        secondary = Teal,
        background = PageBg,
        surface = Color.White,
        onPrimary = Color.White,
        onBackground = Ink,
        onSurface = Ink
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanlyHome(
    documents: List<PdfDoc>,
    busy: Boolean,
    busyMessage: String,
    pickedImages: List<Uri>,
    onScan: () -> Unit,
    onPickImages: () -> Unit,
    onClearPicked: () -> Unit,
    onRemovePicked: (Int) -> Unit,
    onMovePicked: (Int, Int) -> Unit,
    onCreatePdf: (String, PdfQuality) -> Unit,
    onOpen: (PdfDoc) -> Unit,
    onShare: (PdfDoc) -> Unit,
    onDelete: (PdfDoc) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var selectedQuality by remember { mutableStateOf(PdfQuality.BALANCED) }
    var fileName by remember { mutableStateOf("مستند") }
    androidx.compose.material3.Scaffold(
        containerColor = PageBg,
        contentWindowInsets = WindowInsets.systemBars
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(shape = RoundedCornerShape(18.dp), color = Ink, modifier = Modifier.size(54.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Description, contentDescription = null, tint = Teal, modifier = Modifier.size(30.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Scanly", fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                        Text("سكانلي · مستنداتك في أمان", fontSize = 12.sp, color = Muted)
                    }
                    Surface(color = Color(0xFFE5F8F8), shape = CircleShape) {
                        Text("PDF", color = Color(0xFF008E99), fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp))
                    }
                }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF10233F), Color(0xFF163D61), Color(0xFF087D89))))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("حوّل ورقك إلى PDF", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("امسح المستندات أو اختَر صورًا من جهازك، واجمعها في ملف واحد واضح وخفيف.", color = Color(0xFFD9EAF2), fontSize = 14.sp, lineHeight = 21.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF71F1E5), modifier = Modifier.size(17.dp))
                        Text("بدون علامة مائية · حفظ على جهازك", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    ActionCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.DocumentScanner,
                        title = "تصوير مستند",
                        subtitle = "قصّ وتحسين تلقائي",
                        accent = Teal,
                        onClick = onScan
                    )
                    ActionCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.AddPhotoAlternate,
                        title = "اختيار صور",
                        subtitle = "من معرض الهاتف",
                        accent = Color(0xFF6F83E8),
                        onClick = onPickImages
                    )
                }
            }
            if (busy) {
                item {
                    Surface(color = Color.White, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(25.dp), color = Teal, strokeWidth = 3.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(busyMessage, color = Ink, fontSize = 13.sp)
                        }
                    }
                }
            }
            if (pickedImages.isNotEmpty()) {
                item {
                    Surface(color = Color(0xFFE8F7F8), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, tint = Color(0xFF008F99))
                                Spacer(Modifier.width(8.dp))
                                Text("تم اختيار ${pickedImages.size} صورة", color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                TextButton(onClick = onClearPicked) { Text("إلغاء الكل", color = Muted) }
                            }
                            pickedImages.forEachIndexed { index, _ ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${index + 1}", color = Color(0xFF008F99), fontWeight = FontWeight.Bold, modifier = Modifier.width(25.dp))
                                    Text("صفحة ${index + 1}", color = Ink, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    androidx.compose.material3.IconButton(onClick = { onMovePicked(index, -1) }, enabled = index > 0, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "تحريك لأعلى", tint = if (index > 0) Ink else Muted)
                                    }
                                    androidx.compose.material3.IconButton(onClick = { onMovePicked(index, 1) }, enabled = index < pickedImages.lastIndex, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "تحريك لأسفل", tint = if (index < pickedImages.lastIndex) Ink else Muted)
                                    }
                                    androidx.compose.material3.IconButton(onClick = { onRemovePicked(index) }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الصفحة", tint = Color(0xFFD65C5C))
                                    }
                                }
                            }
                            Button(
                                onClick = { showCreateDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Ink),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("إنشاء ملف PDF من الصور") }
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ملفاتك المحفوظة", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Text("تُحفظ تلقائيًا في Download/Scanly", fontSize = 11.sp, color = Muted)
                    }
                    Surface(color = Color.White, shape = CircleShape) {
                        Text("${documents.size}", color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp))
                    }
                }
            }
            if (documents.isEmpty()) {
                item {
                    Surface(color = Color.White, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 27.dp, horizontal = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = Color(0xFFAAB7C7), modifier = Modifier.size(42.dp))
                            Text("لسه مفيش ملفات", color = Ink, fontWeight = FontWeight.Bold)
                            Text("ابدأ بمسح مستند أو اختيار صور من المعرض.", color = Muted, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                items(documents, key = { it.uri.toString() }) { doc ->
                    DocumentCard(doc, onOpen, onShare, onDelete)
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("إعداد ملف PDF", fontWeight = FontWeight.Bold, color = Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Text("${pickedImages.size} صفحة ستُجمع في ملف PDF واحد.", color = Muted, fontSize = 13.sp)
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("اسم الملف") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("جودة وحجم الملف", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PdfQuality.entries.forEach { option ->
                            FilterChip(
                                selected = selectedQuality == option,
                                onClick = { selectedQuality = option },
                                label = { Text(option.title, fontSize = 11.sp) }
                            )
                        }
                    }
                    Text(
                        when (selectedQuality) {
                            PdfQuality.SMALL -> "حجم أصغر للمشاركة السريعة."
                            PdfQuality.BALANCED -> "توازن مناسب بين الوضوح والحجم."
                            PdfQuality.HIGH -> "وضوح أعلى مع حجم ملف أكبر."
                        },
                        color = Muted,
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showCreateDialog = false; onCreatePdf(fileName, selectedQuality) },
                    enabled = !busy && pickedImages.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink)
                ) { Text("إنشاء وحفظ PDF") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("رجوع") }
            },
            containerColor = Color.White
        )
    }
}

@Composable
private fun ActionCard(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier.height(148.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(color = accent.copy(alpha = 0.13f), shape = RoundedCornerShape(14.dp), modifier = Modifier.size(43.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(25.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontWeight = FontWeight.Bold, color = Ink, fontSize = 15.sp)
                Text(subtitle, color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DocumentCard(
    doc: PdfDoc,
    onOpen: (PdfDoc) -> Unit,
    onShare: (PdfDoc) -> Unit,
    onDelete: (PdfDoc) -> Unit
) {
    var askDelete by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(19.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color(0xFFFFEEEE), shape = RoundedCornerShape(13.dp), modifier = Modifier.size(46.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = Color(0xFFE65353), modifier = Modifier.size(25.dp))
                    }
                }
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(doc.name, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${formatSize(doc.size)}  ·  ${formatDate(doc.modified)}", color = Muted, fontSize = 10.sp)
                }
            }
            Divider(color = Color(0xFFF0F2F6))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onOpen(doc) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 7.dp),
                    border = BorderStroke(1.dp, Color(0xFFE4EAF1))
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp)); Text("فتح", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { onShare(doc) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 7.dp),
                    border = BorderStroke(1.dp, Color(0xFFE4EAF1))
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp)); Text("مشاركة", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { askDelete = true },
                    modifier = Modifier.weight(0.8f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 7.dp),
                    border = BorderStroke(1.dp, Color(0xFFFFE0E0))
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = Color(0xFFD65C5C), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp)); Text("حذف", fontSize = 12.sp, color = Color(0xFFD65C5C))
                }
            }
        }
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("حذف الملف؟") },
            text = { Text("سيتم حذف ${doc.name} من الجهاز.") },
            confirmButton = {
                TextButton(onClick = { askDelete = false; onDelete(doc) }) { Text("حذف", color = Color(0xFFD65C5C)) }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("إلغاء") } }
        )
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.getDefault(), "%.0f KB", kb)
    return String.format(Locale.getDefault(), "%.1f MB", kb / 1024.0)
}

private fun formatDate(seconds: Long): String {
    return try { DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(seconds * 1000)) }
    catch (_: Exception) { "" }
}
