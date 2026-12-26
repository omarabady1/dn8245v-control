package dn8245v.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dn8245v.Platform
import dn8245v.router.RouterHttp
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AndroidPlatform(private val context: Context) : Platform, AutoCloseable {
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /** This app only talks to the router, so it stays on Wi-Fi even when the phone prefers mobile data. */
    private val stayOnWifi = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { connectivity.bindProcessToNetwork(network) }
        override fun onLost(network: Network) { connectivity.bindProcessToNetwork(null) }
    }

    init {
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        connectivity.registerNetworkCallback(wifi, stayOnWifi)
    }

    override fun close() {
        connectivity.unregisterNetworkCallback(stayOnWifi)
        connectivity.bindProcessToNetwork(null)
    }

    override fun load(key: String): String? = settings.getString(key, null)
    override fun save(key: String, value: String?) = settings.edit().putString(key, value).apply()

    /** The key lives in the phone's keystore and can't be copied out of it. */
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    override fun loadSecret(): String? = load(SECRET)?.let { saved ->
        runCatching {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
            cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).decodeToString()
        }.getOrNull()
    }

    override fun saveSecret(value: String?) = save(SECRET, value?.let {
        val cipher = Cipher.getInstance(AES)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        Base64.encodeToString(cipher.iv + cipher.doFinal(it.toByteArray()), Base64.NO_WRAP)
    })

    override fun openRouterPages(http: RouterHttp) {
        context.startActivity(Intent(context, RouterPagesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(RouterPagesActivity.ORIGIN, http.origin).putExtra(RouterPagesActivity.COOKIE, http.cookie("Cookie")).putExtra(RouterPagesActivity.PIN, http.pin))
    }

    private companion object {
        const val KEY = "router-password"
        const val SECRET = "password"
        const val AES = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
