package app.bilume.core.common

import kotlinx.coroutines.CancellationException

sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>

    data class Failure(val error: AppError) : AppResult<Nothing>
}

val AppResult<*>.isSuccess: Boolean
    get() = this is AppResult.Success

val AppResult<*>.isFailure: Boolean
    get() = this is AppResult.Failure

val AppResult<*>.errorOrNull: AppError?
    get() = (this as? AppResult.Failure)?.error

fun <T> AppResult<T>.getOrNull(): T? = when (this) {
    is AppResult.Success -> value
    is AppResult.Failure -> null
}

inline fun <T> AppResult<T>.getOrElse(defaultValue: T): T = when (this) {
    is AppResult.Success -> value
    is AppResult.Failure -> defaultValue
}

inline fun <T> AppResult<T>.getOrElse(onFailure: (AppError) -> T): T = when (this) {
    is AppResult.Success -> value
    is AppResult.Failure -> onFailure(error)
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(value))
    is AppResult.Failure -> this
}

inline fun <T, R> AppResult<T>.flatMap(transform: (T) -> AppResult<R>): AppResult<R> = when (this) {
    is AppResult.Success -> transform(value)
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.onSuccess(action: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) action(value)
    return this
}

inline fun <T> AppResult<T>.onFailure(action: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) action(error)
    return this
}

/**
 * 执行可能抛出异常的操作并包装为 [AppResult]。
 *
 * 协程取消（[CancellationException]）会原样重新抛出，不转换成错误结果。
 * 业务异常请抛出 [AppException] 以保留精确的 [AppError] 分类。
 */
suspend inline fun <T> runCatchingApp(block: suspend () -> T): AppResult<T> = try {
    AppResult.Success(block())
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (throwable: Throwable) {
    AppResult.Failure(throwable.toAppError())
}
