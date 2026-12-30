package com.wy.diary.data.repository

class ServerSession(val server: String,val remoteOwner: String,val token: String)

interface AppRepository {
    suspend fun generation(): String? = null
    suspend fun session(): ServerSession? = null
    suspend fun getLoginStatus(): Boolean
    suspend fun localIdentity(): String
    suspend fun getToken(): String
}
