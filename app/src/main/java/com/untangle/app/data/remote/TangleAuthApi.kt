package com.untangle.app.data.remote

import com.untangle.app.domain.model.AnalysisDetail
import com.untangle.app.domain.model.AnalysisSummaryItem
import com.untangle.app.domain.model.OkResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
data class AuthProfileDto(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val bio: String = "",
    val role: String = "UnTangle Member",
    @SerialName("user_char") val userChar: String = "sparky",
    @SerialName("them_char") val themChar: String = "boba"
)

@Serializable
data class AuthResponse(
    val ok: Boolean = true,
    val profile: AuthProfileDto = AuthProfileDto()
)

@Serializable
data class SignUpRequest(
    val name: String,
    val email: String,
    val password: String,
    @SerialName("user_char") val userChar: String = "sparky",
    @SerialName("them_char") val themChar: String = "boba"
)

@Serializable
data class SignInRequest(
    val email: String,
    val password: String
)

@Serializable
data class ProfileUpdateRequest(
    val email: String,
    val name: String,
    val bio: String,
    @SerialName("user_char") val userChar: String = "sparky",
    @SerialName("them_char") val themChar: String = "boba"
)

@Serializable
data class PasswordUpdateRequest(
    val email: String,
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String
)

interface TangleAuthApi {
    @POST("api/auth/signup")
    suspend fun signUp(@Body request: SignUpRequest): AuthResponse

    @POST("api/auth/signin")
    suspend fun signIn(@Body request: SignInRequest): AuthResponse

    @POST("api/profile")
    suspend fun updateProfile(@Body request: ProfileUpdateRequest): AuthResponse

    @POST("api/auth/password")
    suspend fun updatePassword(@Body request: PasswordUpdateRequest): OkResponse

    @DELETE("api/auth/account")
    suspend fun deleteAccount(@Query("email") email: String): OkResponse

    @GET("api/analyses")
    suspend fun listAnalyses(): List<AnalysisSummaryItem>

    @GET("api/analyses/{id}")
    suspend fun getAnalysisDetail(@Path("id") id: String): AnalysisDetail
}
