package com.deptos.android.data.remote

import com.deptos.android.data.remote.dto.ChangePasswordRequestDto
import com.deptos.android.data.remote.dto.ContractNearRenewalDto
import com.deptos.android.data.remote.dto.DashboardActivityDto
import com.deptos.android.data.remote.dto.DashboardSummaryDto
import com.deptos.android.data.remote.dto.DeleteCheckDto
import com.deptos.android.data.remote.dto.LeaseDto
import com.deptos.android.data.remote.dto.LeaseWriteDto
import com.deptos.android.data.remote.dto.LoginRequestDto
import com.deptos.android.data.remote.dto.MeDto
import com.deptos.android.data.remote.dto.MemberCreateDto
import com.deptos.android.data.remote.dto.MemberDto
import com.deptos.android.data.remote.dto.MemberResetDto
import com.deptos.android.data.remote.dto.MemberUpdateDto
import com.deptos.android.data.remote.dto.MonthlyRentsDto
import com.deptos.android.data.remote.dto.PageDto
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.data.remote.dto.PropertyWriteDto
import com.deptos.android.data.remote.dto.RealmDto
import com.deptos.android.data.remote.dto.RealmUpdateDto
import com.deptos.android.data.remote.dto.RefreshRequestDto
import com.deptos.android.data.remote.dto.RentAdjustmentsRequest
import com.deptos.android.data.remote.dto.RentDetailDto
import com.deptos.android.data.remote.dto.RentPaymentsCreateDto
import com.deptos.android.data.remote.dto.SearchResultDto
import com.deptos.android.data.remote.dto.SecurityDepositCreateDto
import com.deptos.android.data.remote.dto.SecurityDepositDto
import com.deptos.android.data.remote.dto.SignupRequestDto
import com.deptos.android.data.remote.dto.SignupStatusDto
import com.deptos.android.data.remote.dto.SyncPullRequestDto
import com.deptos.android.data.remote.dto.SyncPullResponseDto
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.data.remote.dto.TenantRentsDto
import com.deptos.android.data.remote.dto.TenantTerminateRequest
import com.deptos.android.data.remote.dto.TenantTerminationResponseDto
import com.deptos.android.data.remote.dto.TenantWriteDto
import com.deptos.android.data.remote.dto.TodoListDto
import com.deptos.android.data.remote.dto.TokenResponseDto
import com.deptos.android.data.remote.dto.DocumentDto
import com.deptos.android.data.remote.dto.EmailLogDto
import com.deptos.android.data.remote.dto.EmailSendDto
import com.deptos.android.data.remote.dto.SmtpTestRequestDto
import com.deptos.android.data.remote.dto.SmtpTestResponseDto
import com.deptos.android.data.remote.dto.TemplateCreateDto
import com.deptos.android.data.remote.dto.TemplateDto
import com.deptos.android.data.remote.dto.WhatsappRemindersDto
import com.deptos.android.data.remote.dto.PaymentMethodCreateDto
import com.deptos.android.data.remote.dto.PaymentMethodDto
import com.deptos.android.data.remote.dto.PaymentMethodUpdateDto
import com.deptos.android.data.remote.dto.ReceiptSeriesCreateDto
import com.deptos.android.data.remote.dto.ReceiptSeriesDto
import com.deptos.android.data.remote.dto.ReceiptSeriesUpdateDto
import kotlinx.serialization.json.JsonElement
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface DeptosApi {
    @GET("api/v1/auth/signup/status")
    suspend fun signupStatus(): SignupStatusDto

    @POST("api/v1/auth/signup")
    suspend fun signup(@Body body: SignupRequestDto): TokenResponseDto

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: LoginRequestDto): TokenResponseDto

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body body: RefreshRequestDto): TokenResponseDto

    @POST("api/v1/auth/logout")
    suspend fun logout(@Body body: RefreshRequestDto)

    @POST("api/v1/auth/logout")
    suspend fun logoutWithToken(
        @Header("Authorization") authorization: String,
        @Body body: RefreshRequestDto,
    )

    @POST("api/v1/auth/change-password")
    suspend fun changePassword(@Body body: ChangePasswordRequestDto)

    @GET("api/v1/auth/me")
    suspend fun me(): MeDto

    @GET("api/v1/auth/me")
    suspend fun meWithToken(@Header("Authorization") authorization: String): MeDto

    @GET("api/v1/realm")
    suspend fun realm(): RealmDto

    @PATCH("api/v1/realm")
    suspend fun updateRealm(@Body body: RealmUpdateDto): RealmDto

    @GET("api/v1/realm/members")
    suspend fun members(@Query("include_inactive") includeInactive: Boolean? = null): List<MemberDto>

    @POST("api/v1/realm/members")
    suspend fun addMember(@Body body: MemberCreateDto): MemberDto

    @DELETE("api/v1/realm/members/{id}")
    suspend fun removeMember(@Path("id") id: Int)

    @GET("api/v1/properties")
    suspend fun properties(
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("q") q: String? = null,
        @Query("kind") kind: String? = null,
        @Query("status") status: String? = null,
        @Query("updated_since") updatedSince: String? = null,
    ): PageDto<PropertyDto>

    @POST("api/v1/properties")
    suspend fun createProperty(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: PropertyWriteDto,
    ): PropertyDto

    @GET("api/v1/properties/{id}")
    suspend fun getProperty(@Path("id") id: Int): PropertyDto

    @PATCH("api/v1/properties/{id}")
    suspend fun updateProperty(
        @Path("id") id: Int,
        @Body body: JsonElement,
    ): PropertyDto

    @DELETE("api/v1/properties/{id}")
    suspend fun deleteProperty(@Path("id") id: Int)

    @GET("api/v1/leases")
    suspend fun leases(
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("active") active: Boolean? = null,
        @Query("updated_since") updatedSince: String? = null,
    ): PageDto<LeaseDto>

    @POST("api/v1/leases")
    suspend fun createLease(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: LeaseWriteDto,
    ): LeaseDto

    @GET("api/v1/leases/{id}")
    suspend fun getLease(@Path("id") id: Int): LeaseDto

    @PATCH("api/v1/leases/{id}")
    suspend fun updateLease(
        @Path("id") id: Int,
        @Body body: JsonElement,
    ): LeaseDto

    @DELETE("api/v1/leases/{id}")
    suspend fun deleteLease(@Path("id") id: Int)

    @GET("api/v1/tenants")
    suspend fun tenants(
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("q") q: String? = null,
        @Query("status") status: String? = null,
        @Query("updated_since") updatedSince: String? = null,
    ): PageDto<TenantDto>

    @POST("api/v1/tenants")
    suspend fun createTenant(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: TenantWriteDto,
    ): TenantDto

    @PATCH("api/v1/tenants/{id}")
    suspend fun updateTenant(
        @Path("id") id: Int,
        @Body body: JsonElement,
    ): TenantDto

    @DELETE("api/v1/tenants/{id}")
    suspend fun deleteTenant(@Path("id") id: Int)

    @POST("api/v1/tenants/{id}/deposits")
    suspend fun addDeposit(
        @Path("id") id: Int,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: SecurityDepositCreateDto,
    ): SecurityDepositDto

    @POST("api/v1/tenants/{id}/renew")
    suspend fun renewTenant(
        @Path("id") id: Int,
        @Header("Idempotency-Key") idempotencyKey: String,
    ): Response<TenantDto>

    @POST("api/v1/tenants/{id}/terminate")
    suspend fun terminateTenant(
        @Path("id") id: Int,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: TenantTerminateRequest,
    ): TenantTerminationResponseDto

    @GET("api/v1/tenants/{id}")
    suspend fun getTenant(@Path("id") id: Int): TenantDto

    @GET("api/v1/rents/{year}/{month}")
    suspend fun monthlyRents(
        @Path("year") year: Int,
        @Path("month") month: Int,
        @Query("status") status: String? = null,
    ): MonthlyRentsDto

    @GET("api/v1/rents/tenant/{tenant_id}")
    suspend fun tenantRents(@Path("tenant_id") tenantId: Int): TenantRentsDto

    @GET("api/v1/rents/tenant/{tenant_id}/{term}")
    suspend fun rentDetail(
        @Path("tenant_id") tenantId: Int,
        @Path("term") term: Long,
    ): RentDetailDto

    @POST("api/v1/rents/tenant/{tenant_id}/{term}/payments")
    suspend fun recordRentPayment(
        @Path("tenant_id") tenantId: Int,
        @Path("term") term: Long,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: RentPaymentsCreateDto,
    ): RentDetailDto

    @PATCH("api/v1/rents/tenant/{tenant_id}/{term}/adjustments")
    suspend fun adjustRent(
        @Path("tenant_id") tenantId: Int,
        @Path("term") term: Long,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: RentAdjustmentsRequest,
    ): RentDetailDto

    @GET("api/v1/search")
    suspend fun search(
        @Query("q") q: String,
        @Query("limit") limit: Int = 10,
    ): SearchResultDto

    @GET("api/v1/dashboard/contracts-near-renewal")
    suspend fun contractsNearRenewal(@Query("days") days: Int = 7): List<ContractNearRenewalDto>

    @GET("api/v1/dashboard/summary")
    suspend fun dashboardSummary(
        @Query("year") year: Int? = null,
        @Query("month") month: Int? = null,
        @Query("days") days: Int = 7,
    ): DashboardSummaryDto

    @GET("api/v1/dashboard/activity/{year}")
    suspend fun dashboardActivity(@Path("year") year: Int): DashboardActivityDto

    @GET("api/v1/todos")
    suspend fun todos(): TodoListDto

    @Streaming
    @GET("api/v1/csv/{report}/{year}")
    suspend fun exportCsv(
        @Path("report") report: String,
        @Path("year") year: Int,
    ): ResponseBody

    @POST("api/v1/sync/pull")
    suspend fun syncPull(@Body body: SyncPullRequestDto): SyncPullResponseDto

    @GET("api/v1/templates")
    suspend fun templates(
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("q") q: String? = null,
        @Query("kind") kind: String? = null,
        @Query("updated_since") updatedSince: String? = null,
    ): PageDto<TemplateDto>

    @POST("api/v1/templates")
    suspend fun createTemplate(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: TemplateCreateDto,
    ): TemplateDto

    @PATCH("api/v1/templates/{id}")
    suspend fun updateTemplate(
        @Path("id") id: Int,
        @Body body: JsonElement,
    ): TemplateDto

    @DELETE("api/v1/templates/{id}")
    suspend fun deleteTemplate(@Path("id") id: Int)

    @GET("api/v1/documents")
    suspend fun documents(
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("tenant_id") tenantId: Int? = null,
        @Query("kind") kind: String? = null,
        @Query("q") q: String? = null,
        @Query("updated_since") updatedSince: String? = null,
    ): PageDto<DocumentDto>

    @Multipart
    @POST("api/v1/documents")
    suspend fun uploadDocument(
        @Part("name") name: RequestBody,
        @Part("kind") kind: RequestBody,
        @Part("tenant_id") tenantId: RequestBody? = null,
        @Part("text") text: RequestBody? = null,
        @Part("expiry_date") expiryDate: RequestBody? = null,
        @Part file: MultipartBody.Part? = null,
    ): DocumentDto

    @GET("api/v1/documents/{id}")
    suspend fun document(@Path("id") id: Int): DocumentDto

    @Streaming
    @GET("api/v1/documents/{id}/download")
    suspend fun downloadDocument(@Path("id") id: Int): ResponseBody

    @PATCH("api/v1/documents/{id}")
    suspend fun updateDocument(
        @Path("id") id: Int,
        @Body body: JsonElement,
    ): DocumentDto

    @DELETE("api/v1/documents/{id}")
    suspend fun deleteDocument(@Path("id") id: Int)

    @POST("api/v1/emails/send")
    suspend fun sendEmail(@Body body: EmailSendDto): EmailLogDto

    @GET("api/v1/emails")
    suspend fun emails(
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("tenant_id") tenantId: Int? = null,
    ): PageDto<EmailLogDto>

    @POST("api/v1/realm/test-smtp")
    suspend fun testSmtp(@Body body: SmtpTestRequestDto): SmtpTestResponseDto

    @PATCH("api/v1/realm/members/{id}")
    suspend fun updateMember(
        @Path("id") userId: Int,
        @Body body: MemberUpdateDto,
    ): MemberDto

    @POST("api/v1/realm/members/{id}/activate")
    suspend fun activateMember(@Path("id") userId: Int): MemberDto

    @POST("api/v1/realm/members/{id}/deactivate")
    suspend fun deactivateMember(@Path("id") userId: Int): MemberDto

    @POST("api/v1/realm/members/{id}/password")
    suspend fun resetMemberPassword(
        @Path("id") userId: Int,
        @Body body: MemberResetDto,
    )

    @GET("api/v1/properties/{id}/delete-check")
    suspend fun propertyDeleteCheck(@Path("id") id: Int): DeleteCheckDto

    @GET("api/v1/leases/{id}/delete-check")
    suspend fun leaseDeleteCheck(@Path("id") id: Int): DeleteCheckDto

    @GET("api/v1/tenants/{id}/delete-check")
    suspend fun tenantDeleteCheck(@Path("id") id: Int): DeleteCheckDto

    @GET("api/v1/reminders/whatsapp")
    suspend fun whatsappReminders(
        @Query("unpaid_days") unpaidDays: Int = 0,
        @Query("contract_days") contractDays: Int = 30,
        @Query("document_days") documentDays: Int = 30,
    ): WhatsappRemindersDto

    @GET("api/v1/realm/payment-methods")
    suspend fun paymentMethods(
        @Query("include_inactive") includeInactive: Boolean = false,
    ): List<PaymentMethodDto>

    @POST("api/v1/realm/payment-methods")
    suspend fun createPaymentMethod(@Body body: PaymentMethodCreateDto): PaymentMethodDto

    @PATCH("api/v1/realm/payment-methods/{id}")
    suspend fun updatePaymentMethod(
        @Path("id") id: Int,
        @Body body: PaymentMethodUpdateDto,
    ): PaymentMethodDto

    @DELETE("api/v1/realm/payment-methods/{id}")
    suspend fun deletePaymentMethod(@Path("id") id: Int)

    @GET("api/v1/realm/receipt-series")
    suspend fun receiptSeries(): List<ReceiptSeriesDto>

    @POST("api/v1/realm/receipt-series")
    suspend fun createReceiptSeries(@Body body: ReceiptSeriesCreateDto): ReceiptSeriesDto

    @PATCH("api/v1/realm/receipt-series/{id}")
    suspend fun updateReceiptSeries(
        @Path("id") id: Int,
        @Body body: ReceiptSeriesUpdateDto,
    ): ReceiptSeriesDto

    @DELETE("api/v1/realm/receipt-series/{id}")
    suspend fun deleteReceiptSeries(@Path("id") id: Int)
}
