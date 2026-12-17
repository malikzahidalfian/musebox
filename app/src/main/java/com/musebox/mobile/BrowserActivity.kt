package com.musebox.mobile

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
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
