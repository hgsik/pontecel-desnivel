package br.pontecel.desnivel

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Casca nativa do PonteCel Desnível: abre a página do app (copiada para dentro do APK) num WebView.
 * A página é servida em https://appassets.androidplatform.net/web/ para ter origem segura (GPS e fetch funcionam).
 * O Leaflet também vem de dentro do APK; só o mapa (OpenStreetMap) e as altitudes usam a internet.
 */
class MainActivity : ComponentActivity() {

    private lateinit var web: WebView
    private lateinit var carregador: WebViewAssetLoader

    // Pedido de GPS da página esperando a resposta do Android
    private var gpsOrigem: String? = null
    private var gpsCallback: GeolocationPermissions.Callback? = null

    private val pedirLocalizacao = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultado ->
        val ok = resultado.values.any { it }
        gpsCallback?.invoke(gpsOrigem, ok, false)
        gpsCallback = null
        gpsOrigem = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE)
        )
        super.onCreate(savedInstanceState)

        carregador = WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        // Topo teal atrás da barra de status; base branca atrás da barra de navegação (continua o painel).
        val raiz = FrameLayout(this).apply { setBackgroundColor(0xFF0F766E.toInt()) }
        val conteudo = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        web = WebView(this)
        conteudo.addView(web, FrameLayout.LayoutParams(-1, -1))
        raiz.addView(conteudo, FrameLayout.LayoutParams(-1, -1))
        setContentView(raiz)

        ViewCompat.setOnApplyWindowInsetsListener(raiz) { v, insets ->
            // Na tela cheia o mapa ocupa tudo, inclusive a área do furo da câmera.
            val tipos = if (emTelaCheia) 0 else WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            val b = insets.getInsets(tipos)
            v.setPadding(b.left, b.top, b.right, 0)
            conteudo.setPadding(0, 0, 0, b.bottom)
            WindowInsetsCompat.CONSUMED
        }

        // O service worker do site não serve aqui (os arquivos já estão no APK) e poderia
        // segurar uma versão antiga depois de atualizar o app. Bloqueia o registro.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse =
                    WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), null)
            })
        }

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            // Ignora o tamanho de fonte do sistema: com letra grande o painel não cabe e o mapa encolhe.
            textZoom = 100
            allowFileAccess = false
            allowContentAccess = false
            val versao = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "1"
            userAgentString = "$userAgentString PonteCelDesnivel/$versao"
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                // Leaflet pedido ao CDN: entrega a cópia que vai no APK (abre mais rápido e funciona sem internet).
                if (url.host == "unpkg.com" && url.path.orEmpty().startsWith("/leaflet@1.9.4/dist/")) {
                    val arquivo = url.path!!.removePrefix("/leaflet@1.9.4/dist/")
                    return carregador.shouldInterceptRequest(Uri.parse("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/leaflet/$arquivo"))
                }
                return carregador.shouldInterceptRequest(url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == WebViewAssetLoader.DEFAULT_DOMAIN) return false
                // Links para fora (ex.: créditos do mapa) abrem no navegador.
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                if (temLocalizacao()) {
                    callback.invoke(origin, true, false)
                } else {
                    gpsCallback?.invoke(gpsOrigem, false, false)
                    gpsOrigem = origin
                    gpsCallback = callback
                    pedirLocalizacao.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    )
                }
            }
        }

        // Botão "Compartilhar" da página: o WebView não tem navigator.share, então a página manda o texto
        // para cá (só aceito vindo da própria página do app) e abre a tela de compartilhar do Android.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(
                web, "PonteCelAndroid", setOf("https://${WebViewAssetLoader.DEFAULT_DOMAIN}")
            ) { _, mensagem, _, quadroPrincipal, _ ->
                val texto = mensagem.data
                if (quadroPrincipal && !texto.isNullOrBlank()) {
                    val envio = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, texto.take(4000))
                    }
                    runCatching { startActivity(Intent.createChooser(envio, "Compartilhar medição")) }
                }
            }
        }

        // Botão "Tela cheia" do mapa: esconde a barra de status e a de navegação
        // (deslizar da borda mostra de novo por um instante).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(
                web, "PonteCelTela", setOf("https://${WebViewAssetLoader.DEFAULT_DOMAIN}")
            ) { _, mensagem, _, quadroPrincipal, _ ->
                if (quadroPrincipal) telaCheia(mensagem.data == "1")
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/web/index.html")
    }

    private var emTelaCheia = false

    private fun telaCheia(ligar: Boolean) {
        emTelaCheia = ligar
        ViewCompat.requestApplyInsets(window.decorView)
        val controle = WindowCompat.getInsetsController(window, window.decorView)
        if (ligar) {
            controle.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controle.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controle.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun temLocalizacao() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() { super.onPause(); web.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
