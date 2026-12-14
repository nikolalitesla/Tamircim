package com.tamircim.app.data.business

import com.tamircim.app.data.auth.SupabaseNotConfiguredException
import com.tamircim.app.data.remote.SupabaseClientProvider
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * Keşif listesinde gösterilen işletme özeti.
 *
 * Yalnızca `public_businesses` görünümündeki herkese açık alanlar kullanılır;
 * telefon ve e-posta gibi iletişim bilgileri istenmez.
 */
@Serializable
data class BusinessSummary(
    val id: String,
    val name: String,
    val description: String? = null,
    val address: String,
    val city: String,
    val district: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

/**
 * Yayınlanmış işletmelerin okunması.
 *
 * `public_businesses` görünümü `security_invoker = true` olduğu için alttaki
 * tablonun RLS politikası geçerlidir; anonim kullanıcı yalnızca yayındaki
 * (`status = 'published'`) işletmeleri görür. Bu yüzden giriş gerekmez.
 */
class BusinessRepository(
    private val postgrest: Postgrest? = SupabaseClientProvider.client?.postgrest
) {

    val isConfigured: Boolean
        get() = postgrest != null

    suspend fun getPublishedBusinesses(): Result<List<BusinessSummary>> {
        val currentPostgrest = postgrest
            ?: return Result.failure(SupabaseNotConfiguredException())
        return try {
            val businesses = currentPostgrest
                .from("public_businesses")
                .select {
                    order("name", Order.ASCENDING)
                }
                .decodeList<BusinessSummary>()
            Result.success(businesses)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }
}
