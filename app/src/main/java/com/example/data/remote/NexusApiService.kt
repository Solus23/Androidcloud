package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Streaming
import retrofit2.http.Url
import java.util.concurrent.TimeUnit

data class DeviceRegisterRequest(
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "device_name") val deviceName: String,
    val model: String,
    @Json(name = "android_version") val androidVersion: String,
    @Json(name = "supported_abis") val supportedAbis: List<String>
)

data class DevicePairRequest(
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "pairing_code") val pairingCode: String,
    @Json(name = "device_name") val deviceName: String,
    val model: String,
    @Json(name = "android_version") val androidVersion: String,
    @Json(name = "supported_abis") val supportedAbis: List<String>,
    val nonce: String
)

data class DevicePairResponse(
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "access_token") val accessToken: String,
    @Json(name = "refresh_token") val refreshToken: String? = null,
    val status: String = "paired"
)

data class DeviceStatusResponse(
    val status: String,
    @Json(name = "backend_version") val backendVersion: String? = null,
    @Json(name = "device_id") val deviceId: String? = null,
    @Json(name = "pending_sessions") val pendingSessions: Int = 0
)

data class HeartbeatRequest(
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "battery_percent") val batteryPercent: Int,
    @Json(name = "is_charging") val isCharging: Boolean,
    @Json(name = "ram_available_mb") val ramAvailableMb: Long,
    @Json(name = "network_transport") val networkTransport: String,
    @Json(name = "accessibility_enabled") val accessibilityEnabled: Boolean,
    @Json(name = "can_install_packages") val canInstallPackages: Boolean,
    @Json(name = "media_projection_active") val mediaProjectionActive: Boolean,
    @Json(name = "active_session_id") val activeSessionId: String? = null
)

data class CommandDto(
    @Json(name = "command_id") val commandId: String,
    val type: String,
    @Json(name = "session_id") val sessionId: String? = null,
    @Json(name = "apk_id") val apkId: String? = null,
    @Json(name = "agent_id") val agentId: String? = null,
    @Json(name = "agent_provider") val agentProvider: String? = null,
    @Json(name = "agent_display_name") val agentDisplayName: String? = null,
    @Json(name = "package_name") val packageName: String? = null,
    @Json(name = "apk_name") val apkName: String? = null,
    @Json(name = "apk_version") val apkVersion: String? = null,
    @Json(name = "apk_sha256") val apkSha256: String? = null,
    @Json(name = "download_url") val downloadUrl: String? = null,
    @Json(name = "test_objectives") val testObjectives: String? = null,
    @Json(name = "requested_operations") val requestedOperations: List<String>? = null,
    @Json(name = "required_permissions") val requiredPermissions: List<String>? = null,
    @Json(name = "data_collection_scope") val dataCollectionScope: String? = null,
    @Json(name = "test_plan_json") val testPlanJson: String? = null,
    @Json(name = "expires_at") val expiresAt: Long? = null,
    @Json(name = "max_duration_sec") val maxDurationSec: Int? = null,
    @Json(name = "max_action_count") val maxActionCount: Int? = null,
    val repo: String? = null,
    @Json(name = "commit_sha") val commitSha: String? = null,
    @Json(name = "pr_number") val prNumber: Int? = null
)

data class CommandAckRequest(
    @Json(name = "device_id") val deviceId: String,
    val status: String = "acknowledged"
)

data class CommandResultRequest(
    @Json(name = "device_id") val deviceId: String,
    val status: String,
    val message: String,
    @Json(name = "session_id") val sessionId: String? = null
)

data class ApprovalDecisionRequest(
    @Json(name = "device_id") val deviceId: String,
    val approved: Boolean,
    val note: String? = null
)

data class SessionStatusUpdateRequest(
    val status: String,
    val message: String? = null
)

data class GenericApiResponse(
    val ok: Boolean = true,
    val message: String? = null
)

/**
 * Versioned Universal REST API contract under `/api/v1/`.
 */
interface NexusApiService {
    @POST("api/v1/devices/register")
    suspend fun registerDevice(@Body body: DeviceRegisterRequest): Response<GenericApiResponse>

    @POST("api/v1/devices/pair")
    suspend fun pairDevice(@Body body: DevicePairRequest): Response<DevicePairResponse>

    @GET("api/v1/devices/status")
    suspend fun getDeviceStatus(): Response<DeviceStatusResponse>

    @POST("api/v1/devices/heartbeat")
    suspend fun sendHeartbeat(@Body body: HeartbeatRequest): Response<GenericApiResponse>

    @DELETE("api/v1/devices/{device_id}")
    suspend fun removeDevice(@Path("device_id") deviceId: String): Response<GenericApiResponse>

    @GET("api/v1/devices/{device_id}/commands")
    suspend fun pollCommands(@Path("device_id") deviceId: String): Response<List<CommandDto>>

    @POST("api/v1/commands/{command_id}/acknowledge")
    suspend fun acknowledgeCommand(
        @Path("command_id") commandId: String,
        @Body body: CommandAckRequest
    ): Response<GenericApiResponse>

    @POST("api/v1/commands/{command_id}/result")
    suspend fun submitCommandResult(
        @Path("command_id") commandId: String,
        @Body body: CommandResultRequest
    ): Response<GenericApiResponse>

    @POST("api/v1/sessions/{session_id}/approval")
    suspend fun submitApproval(
        @Path("session_id") sessionId: String,
        @Body body: ApprovalDecisionRequest
    ): Response<GenericApiResponse>

    @POST("api/v1/sessions/{session_id}/status")
    suspend fun updateSessionStatus(
        @Path("session_id") sessionId: String,
        @Body body: SessionStatusUpdateRequest
    ): Response<GenericApiResponse>

    @POST("api/v1/sessions/{session_id}/report")
    suspend fun uploadReport(
        @Path("session_id") sessionId: String,
        @Body reportJson: RequestBody
    ): Response<GenericApiResponse>

    @Multipart
    @POST("api/v1/sessions/{session_id}/screenshots")
    suspend fun uploadScreenshot(
        @Path("session_id") sessionId: String,
        @Part file: MultipartBody.Part
    ): Response<GenericApiResponse>

    @Streaming
    @GET
    suspend fun downloadFile(@Url fileUrl: String): Response<ResponseBody>
}

object NexusRestClient {

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    /**
     * Validates that the backend URL is strictly HTTPS (never sends Bearer credentials over plaintext HTTP).
     */
    fun validateHttpsBaseUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Backend URL is required"))
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("Enter a valid URL (e.g. https://nexus.example.workers.dev)"))
        if (!parsed.isHttps) {
            return Result.failure(IllegalArgumentException("Only HTTPS backend URLs are permitted for security"))
        }
        return Result.success("$trimmed/")
    }

    fun build(
        baseUrl: String,
        tokenProvider: () -> String?
    ): Result<NexusApiService> {
        val validated = validateHttpsBaseUrl(baseUrl).getOrElse { return Result.failure(it) }

        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization")
        }

        val okHttp = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val reqBuilder = chain.request().newBuilder()
                    .header("Accept", "application/json")
                    .header("X-Nexus-Client", "android-companion/1.0")
                val token = tokenProvider()
                if (!token.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "Bearer $token")
                }
                chain.proceed(reqBuilder.build())
            }
            .addInterceptor(logging)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(validated)
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()

        return Result.success(retrofit.create(NexusApiService::class.java))
    }

    fun buildDownloadClient(tokenProvider: () -> String?): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val builder = chain.request().newBuilder()
                val token = tokenProvider()
                if (!token.isNullOrBlank()) {
                    builder.header("Authorization", "Bearer $token")
                }
                chain.proceed(builder.build())
            }
            .build()
}
