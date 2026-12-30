package com.clypzo.tv

import android.content.Context
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Modern bundled trust roots for old Android TV firmware.
 *
 * Some Android 7-era TVs ship a root store that predates roots such as
 * ISRG Root X1/X2 and the Google Trust Services roots, so valid HTTPS
 * endpoints fail with "Trust anchor for certification path not found"
 * before any data loads. The app therefore bundles a current Mozilla
 * root bundle (`res/raw/cacert.pem`, also referenced by the network
 * security config) and trusts the UNION of the device store and the
 * bundled store. Certificate and hostname verification stay fully on:
 * a chain must still validate against a real root, nothing is
 * trust-all.
 *
 * [init] must run before any HTTP client is built (MainActivity does
 * it first in onCreate); every client in the app is created through
 * [builder] so API, Coil images, the Media3 player datasource,
 * subtitles, remote config and the update download all share it.
 */
object TvTrust {

    @Volatile
    private var socketFactory: SSLSocketFactory? = null

    @Volatile
    private var trustManager: X509TrustManager? = null

    fun init(context: Context) {
        if (socketFactory != null) return
        synchronized(this) {
            if (socketFactory != null) return
            runCatching {
                val system = systemTrustManager()
                val bundled = bundledTrustManager(context.applicationContext)
                val composite = CompositeTrustManager(system, bundled)
                val sslContext = SSLContext.getInstance("TLS")
                sslContext.init(null, arrayOf<TrustManager>(composite), null)
                trustManager = composite
                socketFactory = sslContext.socketFactory
            }
            // On any failure the clients fall back to the platform
            // store, which is exactly the previous behaviour.
        }
    }

    /** OkHttp builder preconfigured with the union trust store. */
    fun builder(): OkHttpClient.Builder {
        val builder = OkHttpClient.Builder()
        val factory = socketFactory
        val manager = trustManager
        if (factory != null && manager != null) {
            builder.sslSocketFactory(factory, manager)
        }
        return builder
    }

    private fun systemTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(
            TrustManagerFactory.getDefaultAlgorithm(),
        )
        factory.init(null as KeyStore?)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private fun bundledTrustManager(context: Context): X509TrustManager {
        val certificates = context.resources.openRawResource(R.raw.cacert).use { input ->
            CertificateFactory.getInstance("X.509").generateCertificates(input)
        }
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null, null)
        certificates.forEachIndexed { index, certificate ->
            keyStore.setCertificateEntry("bundled-root-$index", certificate)
        }
        val factory = TrustManagerFactory.getInstance(
            TrustManagerFactory.getDefaultAlgorithm(),
        )
        factory.init(keyStore)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    /**
     * Validates against the device store first, then the bundled
     * roots. Only if BOTH reject the chain is the certificate refused.
     */
    private class CompositeTrustManager(
        private val system: X509TrustManager,
        private val bundled: X509TrustManager,
    ) : X509TrustManager {

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                system.checkClientTrusted(chain, authType)
            } catch (systemFailure: CertificateException) {
                bundled.checkClientTrusted(chain, authType)
            }
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                system.checkServerTrusted(chain, authType)
            } catch (systemFailure: CertificateException) {
                bundled.checkServerTrusted(chain, authType)
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            (system.acceptedIssuers.asList() + bundled.acceptedIssuers.asList())
                .distinctBy { it.subjectX500Principal.name }
                .toTypedArray()
    }
}
