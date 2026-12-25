package com.solaxmonitor.app.data.api

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(val error: ApiError) : ApiResult<Nothing>
}

enum class ApiError { NotConfigured, Offline, Authentication, Permission, RateLimited, Server, Unexpected }

/** Response codes from Appendix 1. Null means success. */
fun errorForCode(code: Int): ApiError? = when (code) {
    10000 -> null
    10400, 10401, 10402 -> ApiError.Authentication
    10403, 10500, 10505, 10506 -> ApiError.Permission
    10405, 10406 -> ApiError.RateLimited
    10001, 10200, 11500 -> ApiError.Server
    else -> ApiError.Unexpected
}

fun errorForHttpStatus(status: Int): ApiError = when (status) {
    401 -> ApiError.Authentication
    403 -> ApiError.Permission
    429 -> ApiError.RateLimited
    in 500..599 -> ApiError.Server
    else -> ApiError.Unexpected
}
