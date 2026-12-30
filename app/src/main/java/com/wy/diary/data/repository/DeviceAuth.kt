package com.wy.diary.data.repository

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.wy.diary.data.model.ApiResponse
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.GET
import retrofit2.http.DELETE
import retrofit2.http.Header
import com.wy.diary.data.remote.RetrofitClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class DeviceGrant(val owner: String, val token: String)
internal class ServerInfo(val service: String,val protocol: Int)

internal fun serverOrigin(input: String, debug: Boolean): String {
    val raw = input.trim().removeSuffix("/")
    val url = raw.toHttpUrlOrNull()
    check(url != null && raw.matches(Regex("https?://[^/@?#\\\\\\s]+")) &&
        url.username.isEmpty() && url.password.isEmpty() && url.encodedPath == "/") {
        "请输入完整服务器地址，只包含协议、主机和端口"
    }
    check(url.isHttps || debug) { "正式版需要 HTTPS 服务器" }
    return url.toString().removeSuffix("/")
}

internal fun deviceApi(origin: String): DeviceApi = Retrofit.Builder()
    .baseUrl(origin)
    .client(RetrofitClient.getOkHttpClient().newBuilder().callTimeout(12,TimeUnit.SECONDS).build())
    .addConverterFactory(GsonConverterFactory.create()).build().create(DeviceApi::class.java)

internal interface DeviceApi {
    @GET("/auth/android/info")
    suspend fun info(): ApiResponse<ServerInfo>

    @DELETE("/api/android/device")
    suspend fun revoke(@Header("Authorization") bearer: String): ApiResponse<Boolean>

    @POST("/auth/android/pair")
    suspend fun pair(@Body request: Map<String,String>): ApiResponse<DeviceGrant>
}

internal object DeviceVault {
    private const val alias = "diary-device-v1"
    @Synchronized private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        check(create)
        val spec = KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    fun seal(value: String, scope: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        cipher.updateAAD(scope.toByteArray())
        check(cipher.iv.size == 12)
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()),Base64.NO_WRAP)
    }

    fun open(value: String, scope: String): String {
        val bytes = Base64.decode(value,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,bytes,0,12))
        cipher.updateAAD(scope.toByteArray())
        return String(cipher.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8)
    }
}
