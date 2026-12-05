package com.untangle.app.data.remote

import com.untangle.app.domain.model.AdvisorResponse
import com.untangle.app.domain.model.AnalysisDetail
import com.untangle.app.domain.model.AnalyzeRequest
import com.untangle.app.domain.model.HealthResponse
import com.untangle.app.domain.model.OkResponse
import com.untangle.app.domain.model.ProgressResponse
import com.untangle.app.domain.model.UploadResponse
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface TangleApiService {
    @GET("api/health")
    suspend fun getHealth(): HealthResponse

    @GET("api/lenses")
    suspend fun getLensesRaw(): JsonElement

    @GET("api/progress/{job_id}")
    suspend fun getProgress(@Path("job_id") jobId: String): ProgressResponse

    @Multipart
    @POST("api/uploads")
    suspend fun uploadFile(@Part file: MultipartBody.Part): UploadResponse

    @POST("api/analyses")
    suspend fun createAnalysis(@Body request: AnalyzeRequest): AnalysisDetail

    @POST("api/analyses/jobs")
    suspend fun startAnalysisJob(@Body request: AnalyzeRequest): ProgressResponse

    @POST("api/analyses/jobs/{job_id}/step")
    suspend fun stepAnalysisJob(@Path("job_id") jobId: String): ProgressResponse

    @GET("api/analyses/{id}")
    suspend fun getAnalysisDetail(@Path("id") id: String): AnalysisDetail

    @Streaming
    @POST("api/analyze?stream=true")
    suspend fun analyzeChatStream(@Body request: JsonObject): ResponseBody

    @POST("api/advisor")
    suspend fun askAdvisorRaw(@Body request: JsonObject): AdvisorResponse

    @GET("api/reports")
    suspend fun getReportsRaw(@Query("sessionId") sessionId: String? = null): JsonElement

    @DELETE("api/analyses/{id}")
    suspend fun deleteAnalysis(@Path("id") id: String): OkResponse

    @DELETE("api/report")
    suspend fun deleteReport(@Query("id") id: String): JsonObject

    @DELETE("api/reports")
    suspend fun deleteAllReports(): OkResponse
}
