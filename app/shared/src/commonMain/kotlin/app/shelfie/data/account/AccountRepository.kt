package app.shelfie.data.account

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOne
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ApiConfig
import kotlinx.coroutines.Dispatchers
import app.shelfie.data.remote.ApiException
import app.shelfie.data.remote.apiJson
import app.shelfie.data.sync.SyncEngine
import app.shelfie.data.sync.SyncRequest
import app.shelfie.data.sync.SyncResponse
import app.shelfie.data.sync.SyncTransport
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** Where the session token lives. Android: Keystore-encrypted; the web uses the HttpOnly cookie instead. */
interface TokenStore {
    fun get(): String?
    fun set(token: String?)
}

class MemoryTokenStore : TokenStore {
    private var token: String? = null
    override fun get() = token
    override fun set(token: String?) { this.token = token }
}

@Serializable data class AccountUser(val id: String, val email: String? = null, val name: String? = null, val pictureUrl: String? = null)
@Serializable data class AuthConfig(val googleWeb: Boolean = false, val googleToken: Boolean = false, val dev: Boolean = false)
@Serializable private data class SessionResponse(val token: String, val user: AccountUser)
@Serializable private data class MeResponse(val user: AccountUser)
@Serializable private data class IdTokenBody(val idToken: String)
@Serializable data class PublicOptions(val showNotes: Boolean = false, val showRatings: Boolean = true, val showStatuses: Boolean = true)
@Serializable data class PublishRequest(val listId: String, val showNotes: Boolean, val showRatings: Boolean, val showStatuses: Boolean)
@Serializable data class PublicListDto(val listId: String, val slug: String, val url: String, val options: PublicOptions = PublicOptions(), val updatedAt: Long = 0)
@Serializable private data class PublicListsResponse(val lists: List<PublicListDto> = emptyList())
@Serializable private data class DevBody(val email: String, val name: String? = null)

/** The Worker's account routes: sign-in, the current user, sign-out, account deletion and sync. */
class AccountApi(private val client: HttpClient, private val config: ApiConfig, private val tokens: TokenStore) : SyncTransport {
    private val base get() = config.baseUrl.trimEnd('/')
    val baseUrl: String get() = base

    suspend fun config(): AuthConfig = call(AuthConfig.serializer()) { client.get("$base/v1/auth/config") }
    suspend fun me(): AccountUser = call(MeResponse.serializer()) { client.get("$base/v1/me") { auth() } }.user

    suspend fun signInWithGoogleIdToken(idToken: String): AccountUser = session { client.post("$base/v1/auth/google/token") { json(IdTokenBody.serializer(), IdTokenBody(idToken)) } }
    suspend fun signInDev(email: String, name: String?): AccountUser = session { client.post("$base/v1/auth/dev") { json(DevBody.serializer(), DevBody(email, name)) } }
    suspend fun signOut() { runCatching { call(Ok.serializer()) { client.post("$base/v1/auth/signout") { auth(); json(Ok.serializer(), Ok()) } } }; tokens.set(null) }
    suspend fun deleteAccount() { call(Ok.serializer()) { client.delete("$base/v1/account") { auth() } }; tokens.set(null) }

    suspend fun publishList(body: PublishRequest): PublicListDto =
        call(PublicListDto.serializer()) { client.post("$base/v1/public-lists") { auth(); json(PublishRequest.serializer(), body) } }
    suspend fun unpublishList(listId: String) {
        call(Ok.serializer()) { client.delete("$base/v1/public-lists/${listId.encodeURLPathPart()}") { auth() } }
    }
    suspend fun uploadPublicListCard(listId: String, jpeg: ByteArray) {
        call(Ok.serializer()) {
            client.put("$base/v1/public-lists/${listId.encodeURLPathPart()}/og") {
                auth()
                contentType(ContentType.Image.JPEG)
                setBody(jpeg)
            }
        }
    }
    suspend fun myPublicLists(): List<PublicListDto> =
        call(PublicListsResponse.serializer()) { client.get("$base/v1/public-lists") { auth() } }.lists

    override suspend fun sync(request: SyncRequest): SyncResponse =
        call(SyncResponse.serializer()) { client.post("$base/v1/sync") { auth(); json(SyncRequest.serializer(), request) } }

    @Serializable private data class Ok(val ok: Boolean = true)

    private suspend fun session(request: suspend () -> HttpResponse): AccountUser {
        val res = call(SessionResponse.serializer(), request)
        tokens.set(res.token)
        return res.user
    }

    private fun HttpRequestBuilder.auth() { tokens.get()?.let { header(HttpHeaders.Authorization, "Bearer $it") } }
    private fun <T> HttpRequestBuilder.json(serializer: KSerializer<T>, value: T) {
        contentType(ContentType.Application.Json)
        setBody(apiJson.encodeToString(serializer, value))
    }

    private suspend fun <T> call(serializer: KSerializer<T>, request: suspend () -> HttpResponse): T {
        val response = try {
            request()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw ApiException.Offline(e)
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val code = runCatching {
                (apiJson.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject)?.get("error")
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            }.getOrNull()
            throw ApiException.Http(response.status.value, code, "Server error ${response.status.value}")
        }
        return apiJson.decodeFromString(serializer, text)
    }
}

data class AccountState(
    val config: AuthConfig? = null,
    val user: AccountUser? = null,
    val syncing: Boolean = false,
    val lastSyncedAt: Long? = null,
    val error: String? = null,
    val checked: Boolean = false,
)

/**
 * Signed-in state and when to sync: on app start / foreground, after sign-in, ~5 s after local edits,
 * and on "Sync now". Everything works signed out; sync is optional.
 */
@OptIn(FlowPreview::class)
class AccountRepository(
    private val api: AccountApi,
    private val sync: SyncEngine,
    private val tokens: TokenStore,
    databases: DatabaseProvider,
) {
    private val scope = CoroutineScope(SupervisorJob())

    init {
        // Any local write leaves rows dirty; sync shortly after while signed in.
        scope.launch {
            databases.get().syncQueries.countDirty().asFlow().mapToOne(Dispatchers.Default).collect { if (it > 0) onLocalChange() }
        }
    }

    private val _state = MutableStateFlow(AccountState())
    val state: StateFlow<AccountState> = _state.asStateFlow()
    private var debounce: Job? = null

    /** App start and every return to the foreground. */
    fun refresh() {
        scope.launch {
            val config = runCatching { api.config() }.getOrNull()
            val user = try { api.me() } catch (e: ApiException.Http) { if (e.status == 401) tokens.set(null); null } catch (e: Exception) { _state.value.user }
            _state.update { it.copy(config = config ?: it.config, user = user, checked = true, lastSyncedAt = sync.lastSyncedAt()) }
            if (user != null) {
                // Web sign-in comes back through a redirect, so a new account shows up here.
                if (sync.accountId() != user.id) sync.prepareForAccount(user.id)
                syncNow()
            }
        }
    }

    /** Called when local data changes; syncs after things settle for a few seconds. */
    fun onLocalChange() {
        if (_state.value.user == null) return
        debounce?.cancel()
        debounce = scope.launch { delay(5_000); syncNow() }
    }

    fun syncNow() {
        if (_state.value.user == null || _state.value.syncing) return
        scope.launch {
            _state.update { it.copy(syncing = true, error = null) }
            val error = runCatching { sync.sync() }.exceptionOrNull()
            _state.update { it.copy(syncing = false, error = error?.message, lastSyncedAt = sync.lastSyncedAt()) }
        }
    }

    suspend fun signInWithGoogleIdToken(idToken: String) = signedIn(api.signInWithGoogleIdToken(idToken))
    suspend fun signInDev(email: String) = signedIn(api.signInDev(email, null))

    private suspend fun signedIn(user: AccountUser) {
        if (sync.accountId() != user.id) sync.prepareForAccount(user.id)
        _state.update { it.copy(user = user, error = null) }
        syncNow()
    }

    suspend fun signOut(removeData: Boolean) {
        api.signOut()
        sync.forgetAccount(removeData)
        _state.update { it.copy(user = null, lastSyncedAt = null) }
    }

    suspend fun deleteAccount() {
        api.deleteAccount()
        sync.forgetAccount(removeData = false)
        _state.update { it.copy(user = null, lastSyncedAt = null) }
    }
}
