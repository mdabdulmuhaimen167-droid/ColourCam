package com.colorcam.app

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.util.concurrent.Executors
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var sliderPanel: LinearLayout
    private lateinit var filterRow: LinearLayout
    private lateinit var seekSat: SeekBar
    private lateinit var seekCon: SeekBar
    private lateinit var seekBri: SeekBar
    private lateinit var btnPortrait: TextView
    private lateinit var btnFlash: TextView

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var flashOn = false
    private var portraitOn = false
    private var busy = false

    private var sat = 1f
    private var contrast = 1f
    private var bright = 0f
    private var warmth = 0f
    private var selectedPreset = 0

    private val chips = mutableListOf<TextView>()
    private val bg = Executors.newSingleThreadExecutor()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
            else toast("ক্যামেরার পারমিশন ছাড়া অ্যাপ চলবে না")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        sliderPanel = findViewById(R.id.sliderPanel)
        filterRow = findViewById(R.id.filterRow)
        seekSat = findViewById(R.id.seekSat)
        seekCon = findViewById(R.id.seekCon)
        seekBri = findViewById(R.id.seekBri)
        btnPortrait = findViewById(R.id.btnPortrait)
        btnFlash = findViewById(R.id.btnFlash)

        buildFilterChips()
        selectPreset(0)

        listen(seekSat) { sat = it / 50f }
        listen(seekCon) { contrast = 0.5f + it / 100f }
        listen(seekBri) { bright = (it - 50) * 1.5f }

        findViewById<View>(R.id.btnWide).setOnClickListener { zoomTo(0.5f, true) }
        findViewById<View>(R.id.btn1x).setOnClickListener { zoomTo(1f, false) }
        findViewById<View>(R.id.btn2x).setOnClickListener { zoomTo(2f, false) }
        findViewById<View>(R.id.btnAdjust).setOnClickListener {
            sliderPanel.visibility =
                if (sliderPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        btnPortrait.setOnClickListener {
            portraitOn = !portraitOn
            btnPortrait.setTextColor(if (portraitOn) Color.YELLOW else Color.WHITE)
            if (portraitOn) toast("পোর্ট্রেট: মানুষের পেছন ব্লার হবে (ছবি তোলার পর)")
        }
        btnFlash.setOnClickListener {
            flashOn = !flashOn
            btnFlash.setTextColor(if (flashOn) Color.YELLOW else Color.WHITE)
            imageCapture?.flashMode =
                if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        }
        findViewById<View>(R.id.btnFlip).setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            bindCamera()
        }
        findViewById<View>(R.id.btnShutter).setOnClickListener { takePhoto() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) startCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun listen(bar: SeekBar, onChange: (Int) -> Unit) {
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    onChange(p)
                    applyLiveFilter()
                }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    private fun buildFilterChips() {
        ColorEngine.presets.forEachIndexed { i, p ->
            val tv = TextView(this).apply {
                text = p.name
                setTextColor(Color.WHITE)
                textSize = 14f
                setPadding(28, 14, 28, 14)
                setOnClickListener { selectPreset(i) }
            }
            chips.add(tv)
            filterRow.addView(tv)
        }
    }

    private fun selectPreset(i: Int) {
        selectedPreset = i
        val p = ColorEngine.presets[i]
        sat = p.sat
        contrast = p.contrast
        bright = p.bright
        warmth = p.warmth
        seekSat.progress = (sat * 50).toInt()
        seekCon.progress = ((contrast - 0.5f) * 100).toInt()
        seekBri.progress = (bright / 1.5f + 50).toInt()
        chips.forEachIndexed { idx, c ->
            c.setTextColor(if (idx == i) Color.YELLOW else Color.WHITE)
        }
        applyLiveFilter()
    }

    private fun currentFilter() =
        ColorMatrixColorFilter(ColorEngine.matrix(sat, contrast, bright, warmth))

    private fun applyLiveFilter() {
        val paint = Paint().apply { colorFilter = currentFilter() }
        previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            provider = future.get()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val p = provider ?: return
        try {
            p.unbindAll()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setFlashMode(if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                .build()
            val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            camera = p.bindToLifecycle(this, selector, preview, imageCapture)
            applyLiveFilter()
        } catch (e: Exception) {
            toast("ক্যামেরা চালু করা যায়নি: ${e.message}")
        }
    }

    private fun zoomTo(ratio: Float, isWide: Boolean) {
        val cam = camera ?: return
        val zs = cam.cameraInfo.zoomState.value ?: return
        if (isWide && zs.minZoomRatio >= 1f) {
            toast("এই ফোনে ওয়াইড লেন্স পাওয়া যায়নি")
        }
        cam.cameraControl.setZoomRatio(ratio.coerceIn(zs.minZoomRatio, zs.maxZoomRatio))
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        if (busy) return
        busy = true
        capture.takePicture(bg, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val rotation = image.imageInfo.rotationDegrees
                    val raw = image.toBitmap()
                    image.close()
                    var bmp = rotate(raw, rotation)
                    if (portraitOn) bmp = portraitBlur(bmp)
                    bmp = applyColor(bmp)
                    save(bmp)
                    runOnUiThread { toast("ছবি সেভ হয়েছে (Pictures/ColorCam)") }
                } catch (e: Exception) {
                    runOnUiThread { toast("সমস্যা: ${e.message}") }
                } finally {
                    busy = false
                }
            }

            override fun onError(exception: ImageCaptureException) {
                busy = false
                runOnUiThread { toast("ছবি তোলা যায়নি: ${exception.message}") }
            }
        })
    }

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val m = Matrix()
        m.postRotate(degrees.toFloat())
        if (lensFacing == CameraSelector.LENS_FACING_FRONT) m.postScale(-1f, 1f)
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun applyColor(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = currentFilter() }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun portraitBlur(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height

        val scale = 768f / max(w, h)
        val seg = Bitmap.createScaledBitmap(src, (w * scale).toInt(), (h * scale).toInt(), true)

        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        val segmenter = Segmentation.getClient(options)
        val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(seg, 0)))
        segmenter.close()

        val mw = mask.width
        val mh = mask.height
        val buf = mask.buffer
        val px = IntArray(mw * mh)
        for (i in px.indices) {
            val conf = buf.float
            val a = ((conf - 0.3f) / 0.4f).coerceIn(0f, 1f)
            px[i] = (a * 255).toInt() shl 24
        }
        val maskSmall = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        maskSmall.setPixels(px, 0, mw, 0, 0, mw, mh)
        val maskFull = Bitmap.createScaledBitmap(maskSmall, w, h, true)

        val tiny = Bitmap.createScaledBitmap(src, max(1, w / 20), max(1, h / 20), true)
        val blurred = Bitmap.createScaledBitmap(tiny, w, h, true)

        val fg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fgCanvas = Canvas(fg)
        fgCanvas.drawBitmap(src, 0f, 0f, null)
        val maskPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        fgCanvas.drawBitmap(maskFull, 0f, 0f, maskPaint)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(blurred, 0f, 0f, null)
        c.drawBitmap(fg, 0f, 0f, null)
        return out
    }

    private fun save(bmp: Bitmap) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ColorCam_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ColorCam")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("ফাইল তৈরি করা যায়নি")
        contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }
}
