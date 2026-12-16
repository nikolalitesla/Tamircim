package com.tamircim.app.ui.favorites

import com.tamircim.app.data.business.BusinessSummary
import com.tamircim.app.data.business.FavoriteRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Favoriler ekranı ViewModel'inin yükleme, çıkarma ve oturum davranışları. */
class FavoritesViewModelTest {

    private val business1 = BusinessSummary(
        id = "biz-1",
        name = "Test Oto",
        address = "Adres 1",
        city = "İstanbul",
        district = "Kadıköy"
    )
    private val business2 = BusinessSummary(
        id = "biz-2",
        name = "Bakım Servisi",
        address = "Adres 2",
        city = "Ankara",
        district = "Çankaya"
    )

    private fun viewModel(fake: FakeFavoriteRepository): FavoritesViewModel =
        FavoritesViewModel(
            repository = fake,
            testScope = CoroutineScope(Dispatchers.Unconfined)
        )

    @Test
    fun init_signedIn_loadsFavorites() {
        val fake = FakeFavoriteRepository().apply {
            favorites = listOf(business1, business2)
        }
        val viewModel = viewModel(fake)
        val state = viewModel.uiState.value

        assertTrue(state.isSignedIn)
        assertFalse(state.isLoading)
        assertEquals(listOf(business1, business2), state.favorites)
        assertFalse(state.isEmpty)
        assertNull(state.errorMessage)
    }

    @Test
    fun emptyFavorites_stateReportsEmpty() {
        val viewModel = viewModel(FakeFavoriteRepository())
        assertTrue(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun removeFavorite_updatesListImmediatelyAndBlocksDuplicates() {
        val deferred = CompletableDeferred<Result<Unit>>()
        val fake = FakeFavoriteRepository().apply {
            favorites = listOf(business1, business2)
            pendingRemove = deferred
        }
        val viewModel = viewModel(fake)

        viewModel.removeFavorite("biz-1")
        // Sunucu yanıtı gelmeden liste anında güncellenmeli.
        assertEquals(listOf(business2), viewModel.uiState.value.favorites)
        assertTrue("biz-1" in viewModel.uiState.value.removingBusinessIds)
        assertNull(viewModel.uiState.value.infoMessage)

        // İlk istek sürerken ikinci tıklama yok sayılır.
        viewModel.removeFavorite("biz-1")
        assertEquals(listOf("biz-1"), fake.removeCalls)

        deferred.complete(Result.success(Unit))

        val state = viewModel.uiState.value
        assertEquals(listOf(business2), state.favorites)
        assertFalse("biz-1" in state.removingBusinessIds)
        assertEquals("İşletme favorilerden çıkarıldı.", state.infoMessage)
        assertNull(state.errorMessage)
    }

    @Test
    fun removeFavorite_failureRestoresRemovedItemAtOriginalOrder() {
        val fake = FakeFavoriteRepository().apply {
            favorites = listOf(business1, business2)
            failRemove = true
        }
        val viewModel = viewModel(fake)

        viewModel.removeFavorite("biz-1")

        val state = viewModel.uiState.value
        assertEquals(listOf(business1, business2), state.favorites)
        assertEquals(
            "İşletme favorilerden çıkarılamadı. Lütfen tekrar deneyin.",
            state.errorMessage
        )
        assertNull(state.infoMessage)
    }

    @Test
    fun refresh_afterExternalChange_syncsWithRepository() {
        val fake = FakeFavoriteRepository().apply {
            favorites = listOf(business1)
        }
        val viewModel = viewModel(fake)
        assertEquals(listOf(business1), viewModel.uiState.value.favorites)

        // Başka ekranda eklenen/çıkarılan favoriler sunucudan yeniden okunur.
        fake.favorites = listOf(business2)
        viewModel.refresh()

        val state = viewModel.uiState.value
        assertEquals(listOf(business2), state.favorites)
        assertFalse(state.isLoading)
    }

    @Test
    fun removeFavorite_failureKeepsItemAndShowsError() {
        val fake = FakeFavoriteRepository().apply {
            favorites = listOf(business1)
            failRemove = true
        }
        val viewModel = viewModel(fake)

        viewModel.removeFavorite("biz-1")

        val state = viewModel.uiState.value
        assertEquals(listOf(business1), state.favorites)
        assertEquals(
            "İşletme favorilerden çıkarılamadı. Lütfen tekrar deneyin.",
            state.errorMessage
        )
        assertFalse("biz-1" in state.removingBusinessIds)
    }

    @Test
    fun sessionChange_clearsPreviousUsersFavorites() {
        val fake = FakeFavoriteRepository().apply {
            favorites = listOf(business1)
        }
        val viewModel = viewModel(fake)
        assertEquals(listOf(business1), viewModel.uiState.value.favorites)

        fake.setSignedIn(false)

        val state = viewModel.uiState.value
        assertFalse(state.isSignedIn)
        assertTrue(state.favorites.isEmpty())
        assertTrue(state.removingBusinessIds.isEmpty())
    }

    @Test
    fun loadFailure_showsErrorMessage() {
        val fake = FakeFavoriteRepository().apply { failLoad = true }
        val viewModel = viewModel(fake)

        assertEquals(
            "Favori işletmeler yüklenemedi. Lütfen tekrar deneyin.",
            viewModel.uiState.value.errorMessage
        )
        assertFalse(viewModel.uiState.value.isLoading)
    }

    private class FakeFavoriteRepository : FavoriteRepository {
        override val isConfigured: Boolean = true
        override val isSignedIn: Boolean
            get() = signedInFlow.value
        private val signedInFlow = MutableStateFlow(true)
        var favorites: List<BusinessSummary> = emptyList()
        var failLoad: Boolean = false
        var failRemove: Boolean = false
        var pendingRemove: CompletableDeferred<Result<Unit>>? = null
        val removeCalls = mutableListOf<String>()

        fun setSignedIn(value: Boolean) {
            signedInFlow.value = value
        }

        override fun observeSignedIn(): Flow<Boolean> = signedInFlow

        override suspend fun getFavoriteBusinessIds(): Result<Set<String>> =
            Result.success(favorites.map { it.id }.toSet())

        override suspend fun getFavoriteBusinesses(): Result<List<BusinessSummary>> =
            if (failLoad) {
                Result.failure(IllegalStateException("boom"))
            } else {
                Result.success(favorites)
            }

        override suspend fun isFavorite(businessId: String): Result<Boolean> =
            Result.success(favorites.any { it.id == businessId })

        override suspend fun addFavorite(businessId: String): Result<Unit> =
            Result.success(Unit)

        override suspend fun removeFavorite(businessId: String): Result<Unit> {
            removeCalls.add(businessId)
            val pending = pendingRemove
            if (pending != null) return pending.await()
            return if (failRemove) {
                Result.failure(IllegalStateException("boom"))
            } else {
                favorites = favorites.filterNot { it.id == businessId }
                Result.success(Unit)
            }
        }
    }
}
