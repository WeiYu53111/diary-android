package com.wy.diary.data.remote

import com.wy.diary.data.repository.AppRepository
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthInterceptor @Inject constructor(
    private val appRepository: AppRepository
) : Interceptor {
    
    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val session = runBlocking { appRepository.session() }
            ?: throw java.io.IOException("请先配对服务器")
        val path = originalRequest.url.encodedPath
        val query = originalRequest.url.encodedQuery?.let { "?$it" }.orEmpty()
        return chain.proceed(originalRequest.newBuilder()
            .url(session.server + path + query)
            .header("Authorization","Bearer ${session.token}")
            .build())
    }
}
