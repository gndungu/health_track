package com.healthtrack.app.data.remote

import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException

private val errorJson = Json { ignoreUnknownKeys = true }

/** Turns network exceptions into short, human-readable messages. */
fun Throwable.toUserMessage(): String = when (this) {
    is HttpException -> {
        val body = response()?.errorBody()?.string()
        val serverMsg = body?.let {
            runCatching { errorJson.decodeFromString(ErrorResponse.serializer(), it).message }.getOrNull()
        }
        serverMsg ?: when (code()) {
            400 -> "Please check the details you entered."
            401 -> "Incorrect email or password."
            409 -> "An account with this email already exists."
            429 -> "Too many attempts. Please wait and try again."
            in 500..599 -> "The server had a problem. Please try again later."
            else -> "Request failed (${code()})."
        }
    }
    is IOException -> "Can't reach the server. Check your internet connection."
    else -> message ?: "Something went wrong."
}
