package com.musebox.mobile

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.musebox.mobile.databinding.ActivityBrowserBinding
import java.io.File
import java.io.FileOutputStream

class BrowserActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBrowserBinding
    private lateinit var repo: ProfileRepository

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var desktopMode = false
    private var mobileUserAgent = ""
    private var domainGuardEnabled = true
    private var allowedDomains: List<String> = emptyList()
    private var startUrl: String = "https://muse.ai/"

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null

        val uris: Array<Uri>? = if (result.resultCode == RESULT_OK) {
            val data = result.data
            when {
                data?.clipData != null -> {
                    val clip = data.clipData!!
                    Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
                }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
        } else {
            null
        }
        callback.onReceiveValue(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBrowserBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = ProfileRepository(this)
        val settings = repo.getSettings()
        startUrl = settings.museUrl
        domainGuardEnabled = settings.domainGuardEnabled
        allowedDomains = buildAllowedDomains(startUrl)

        val profileName = intent.getStringExtra(EXTRA_PROFILE_NAME) ?: "Muse"
        val profileKey = intent.getStringExtra(EXTRA_PROFILE_KEY) ?: "musebox_default"

        binding.tvActiveProfile.text = profileName

        setupWebView(profileKey)
        setupToolbarButtons()
        setupBackNavigation()

        binding.webView.loadUrl(startUrl)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(profileKey: String) {
        val webView = binding.webView

        // PENTING: setProfile harus dipanggil sebelum loadUrl() agar cookie & storage terisolasi
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.setProfile(webView, profileKey)
            val profileCookieManager = WebViewCompat.getProfile(webView).cookieManager
            profileCookieManager.setAcceptCookie(true)
            profileCookieManager.setAcceptThirdPartyCookies(webView, true)
        } else {
            val fallbackCookies = CookieManager.getInstance()
            fallbackCookies.setAcceptCookie(true)
            fallbackCookies.setAcceptThirdPartyCookies(webView, true)
        }

        val ws = webView.settings
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.databaseEnabled = true
        ws.allowFileAccess = true
        ws.allowContentAccess = true
        ws.mediaPlaybackRequiresUserGesture = false
        ws.javaScriptCanOpenWindowsAutomatically = true
        ws.setSupportMultipleWindows(false)
        ws.loadWithOverviewMode = true
        ws.useWideViewPort = true
        ws.builtInZoomControls = true
        ws.displayZoomControls = false
        ws.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        // Hapus penanda "; wv" agar website mengenali browser seperti Chrome mobile
        mobileUserAgent = ws.userAgentString.replace("; wv)", ")")
        ws.userAgentString = mobileUserAgent

        // Bridge untuk menyimpan file unduhan berjenis blob: / data: ke Galeri atau Download
        webView.addJavascriptInterface(DownloadBridge(), "MuseBoxDownloader")

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme != "http" && scheme != "https") {
                    return true
                }

                if (domainGuardEnabled) {
                    val host = uri.host?.lowercase().orEmpty()
                    val allowed = allowedDomains.any { domain ->
                        host == domain || host.endsWith(".$domain")
                    }
                    if (!allowed) {
                        Toast.makeText(
                            this@BrowserActivity,
                            "Domain dibatasi khusus muse.ai",
                            Toast.LENGTH_SHORT
                        ).show()
                        return true
                    }
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                flushProfileCookies()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.progressBar.progress = newProgress
                binding.progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@BrowserActivity.filePathCallback?.onReceiveValue(null)
                this@BrowserActivity.filePathCallback = filePathCallback

                return try {
                    val intent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    this@BrowserActivity.filePathCallback = null
                    Toast.makeText(
                        this@BrowserActivity,
                        "Gagal membuka pemilih file",
                        Toast.LENGTH_SHORT
                    ).show()
                    false
                }
            }
        }
    }

    private fun handleDownload(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?
    ) {
        val guessedMime = resolveMimeType(url, contentDisposition, mimeType)
        val fileName = sanitizeFileName(
            URLUtil.guessFileName(url, contentDisposition, guessedMime),
            guessedMime
        )

        if (url.startsWith("data:")) {
            saveDataUrlToDevice(url, fileName, guessedMime)
            return
        }

        if (url.startsWith("blob:")) {
            val safeUrl = url.replace("\\", "\\\\").replace("'", "\\'")
            val safeName = fileName.replace("\\", "\\\\").replace("'", "\\'")
            val safeMime = guessedMime.replace("'", "")
            val js = """
                (function() {
                  fetch('$safeUrl')
                    .then(function(r) { return r.blob(); })
                    .then(function(blob) {
                      var reader = new FileReader();
                      reader.onloadend = function() {
                        if (window.MuseBoxDownloader && reader.result) {
                          window.MuseBoxDownloader.saveBase64(reader.result, '$safeName', blob.type || '$safeMime');
                        }
                      };
                      reader.readAsDataURL(blob);
                    })
                    .catch(function() {
                      if (window.MuseBoxDownloader) {
                        window.MuseBoxDownloader.onError('Gagal mengunduh file blob');
                      }
                    });
                })();
            """.trimIndent()
            binding.webView.evaluateJavascript(js, null)
            return
        }

        try {
            val request = DownloadManager.Request(Uri.parse(url))
            request.setMimeType(guessedMime)

            val cookies = getProfileCookies(url)
            if (!cookies.isNullOrBlank()) {
                request.addRequestHeader("Cookie", cookies)
            }
            if (userAgent.isNotBlank()) {
                request.addRequestHeader("User-Agent", userAgent)
            }
            binding.webView.url?.let { referer ->
                request.addRequestHeader("Referer", referer)
            }

            request.setTitle(fileName)
            request.setDescription("Mengunduh dari MuseBox...")
            request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )

            val destinationDir = when {
                guessedMime.startsWith("image/") -> Environment.DIRECTORY_PICTURES
                guessedMime.startsWith("video/") -> Environment.DIRECTORY_MOVIES
                else -> Environment.DIRECTORY_DOWNLOADS
            }
            request.setDestinationInExternalPublicDir(destinationDir, "MuseBox/$fileName")

            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)

            val targetLabel = when (destinationDir) {
                Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES -> "Galeri (MuseBox)"
                else -> "Download/MuseBox"
            }
            Toast.makeText(
                this,
                "Mengunduh $fileName ke $targetLabel...",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Gagal memulai unduhan: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun saveDataUrlToDevice(dataUrl: String, fileName: String, fallbackMime: String) {
        try {
            val commaIdx = dataUrl.indexOf(',')
            if (commaIdx <= 0) {
                Toast.makeText(this, "Format data unduhan tidak valid", Toast.LENGTH_SHORT).show()
                return
            }
            val header = dataUrl.substring(0, commaIdx)
            val base64Part = dataUrl.substring(commaIdx + 1)
            val detectedMime = Regex("data:([^;]+)").find(header)?.groupValues?.get(1) ?: fallbackMime
            val bytes = Base64.decode(base64Part, Base64.DEFAULT)
            val finalName = sanitizeFileName(fileName, detectedMime)

            saveBytesToPublicMedia(bytes, finalName, detectedMime)
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyimpan file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveBytesToPublicMedia(bytes: ByteArray, fileName: String, mimeType: String) {
        val isImage = mimeType.startsWith("image/")
        val isVideo = mimeType.startsWith("video/")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = when {
                isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val relPath = when {
                isImage -> "${Environment.DIRECTORY_PICTURES}/MuseBox"
                isVideo -> "${Environment.DIRECTORY_MOVIES}/MuseBox"
                else -> "${Environment.DIRECTORY_DOWNLOADS}/MuseBox"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val uri = contentResolver.insert(collection, values)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)

                val destLabel = if (isImage || isVideo) "Galeri (MuseBox)" else "Download/MuseBox"
                Toast.makeText(this, "Tersimpan di $destLabel: $fileName", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, "Gagal membuat file tujuan", Toast.LENGTH_SHORT).show()
            }
        } else {
            val baseDir = when {
                isImage -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                isVideo -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            }
            val folder = File(baseDir, "MuseBox")
            if (!folder.exists()) folder.mkdirs()
            val outFile = File(folder, fileName)
            FileOutputStream(outFile).use { it.write(bytes) }
            MediaScannerConnection.scanFile(this, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)

            val destLabel = if (isImage || isVideo) "Galeri (MuseBox)" else "Download/MuseBox"
            Toast.makeText(this, "Tersimpan di $destLabel: $fileName", Toast.LENGTH_LONG).show()
        }
    }

    private fun resolveMimeType(url: String, contentDisposition: String?, mimeType: String?): String {
        if (!mimeType.isNullOrBlank() && mimeType != "application/octet-stream") {
            return mimeType
        }
        val guessedName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        val ext = MimeTypeMap.getFileExtensionFromUrl(guessedName).lowercase()
        val fromExt = if (ext.isNotBlank()) MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) else null
        return fromExt ?: mimeType ?: "application/octet-stream"
    }

    private fun sanitizeFileName(rawName: String, mimeType: String): String {
        val cleaned = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank {
            "muse_${System.currentTimeMillis()}"
        }
        if (cleaned.contains(".")) return cleaned
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
        return if (!ext.isNullOrBlank()) "$cleaned.$ext" else cleaned
    }

    private fun getProfileCookies(url: String): String? {
        return try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.getProfile(binding.webView).cookieManager.getCookie(url)
            } else {
                CookieManager.getInstance().getCookie(url)
            }
        } catch (_: Exception) {
            null
        }
    }

    private inner class DownloadBridge {
        @JavascriptInterface
        fun saveBase64(dataUrl: String, fileName: String, mimeType: String) {
            runOnUiThread {
                saveDataUrlToDevice(dataUrl, fileName, mimeType.ifBlank { "application/octet-stream" })
            }
        }

        @JavascriptInterface
        fun onError(message: String) {
            runOnUiThread {
                Toast.makeText(this@BrowserActivity, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupToolbarButtons() {
        binding.btnSwitchAccount.setOnClickListener {
            flushProfileCookies()
            finish()
        }

        binding.btnReload.setOnClickListener {
            binding.webView.reload()
        }

        binding.btnDesktopMode.setOnClickListener {
            desktopMode = !desktopMode
            val ws = binding.webView.settings
            ws.userAgentString = if (desktopMode) DESKTOP_USER_AGENT else mobileUserAgent
            binding.btnDesktopMode.text = if (desktopMode) "HP" else "PC"
            Toast.makeText(
                this,
                if (desktopMode) "Mode Desktop aktif" else "Mode HP aktif",
                Toast.LENGTH_SHORT
            ).show()
            binding.webView.reload()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    flushProfileCookies()
                    finish()
                }
            }
        })
    }

    private fun flushProfileCookies() {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.getProfile(binding.webView).cookieManager.flush()
            } else {
                CookieManager.getInstance().flush()
            }
        } catch (_: Exception) {
            // Abaikan jika WebView sudah dihancurkan
        }
    }

    private fun buildAllowedDomains(urlStr: String): List<String> {
        val domains = mutableListOf(
            "muse.ai",
            "accounts.google.com",
            "apis.google.com",
            "appleid.apple.com",
            "threads.net",
            "threads.com",
            "instagram.com",
            "facebook.com",
            "auth0.com",
            "clerk.accounts.dev",
            "challenges.cloudflare.com"
        )
        val extraHost = Uri.parse(urlStr).host?.lowercase()
        if (!extraHost.isNullOrBlank() && !domains.contains(extraHost)) {
            domains.add(extraHost)
        }
        return domains
    }

    override fun onPause() {
        flushProfileCookies()
        binding.webView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        binding.webView.onResume()
    }

    override fun onDestroy() {
        flushProfileCookies()
        binding.webView.stopLoading()
        binding.webView.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PROFILE_NAME = "extra_profile_name"
        const val EXTRA_PROFILE_KEY = "extra_profile_key"

        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
