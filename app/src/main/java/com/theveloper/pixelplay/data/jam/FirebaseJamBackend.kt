package com.theveloper.pixelplay.data.jam

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import com.theveloper.pixelplay.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

/**
 * Realtime Database backed Pixel Jam.
 *
 * Firebase is initialised manually from BuildConfig values so the app builds
 * and runs before google-services.json is added. Once the Gradle plugin is
 * wired in, FirebaseApp.getApps() returns the plugin-created app and the manual
 * path is skipped.
 */
class FirebaseJamBackend @Inject constructor(
    @ApplicationContext private val context: Context,
) : JamBackend {

    private object Config {
        val appId: String = BuildConfig.FIREBASE_APP_ID
        val apiKey: String = BuildConfig.FIREBASE_API_KEY
        val projectId: String = BuildConfig.FIREBASE_PROJECT_ID
        val databaseUrl: String = BuildConfig.FIREBASE_DATABASE_URL

        val isValid: Boolean
            get() = appId.isNotBlank() && apiKey.isNotBlank() && databaseUrl.isNotBlank()
    }

    private companion object {
        const val ROOM_TTL_MS = 24L * 60L * 60L * 1000L
        const val MAX_PARTICIPANTS = 32L
        const val NOT_CONFIGURED = "Pixel Jam is not configured. Add the Firebase project first."
    }

    private val _session = MutableStateFlow<JamSession?>(null)
    private val _connection = MutableStateFlow<JamConnectionState>(JamConnectionState.Idle)
    private val _serverOffset = MutableStateFlow(0L)

    override val session: StateFlow<JamSession?> = _session.asStateFlow()
    override val connection: StateFlow<JamConnectionState> = _connection.asStateFlow()
    override val serverTimeOffsetMs: StateFlow<Long> = _serverOffset.asStateFlow()
    override var myUid: String? = null
        private set

    private val firebaseApp: FirebaseApp? by lazy { resolveApp() }
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance(requireApp()) }
    private val database: FirebaseDatabase by lazy {
        val url = Config.databaseUrl.takeIf { it.isNotBlank() }
        if (url != null) FirebaseDatabase.getInstance(requireApp(), url)
        else FirebaseDatabase.getInstance(requireApp())
    }

    override val isConfigured: Boolean by lazy {
        runCatching { firebaseApp != null }.getOrDefault(false)
    }

    private var roomId: String? = null
    private var roomCode: String? = null
    private var roomListener: ValueEventListener? = null
    private var hostDisconnectBound = false
    private var clockBound = false

    override suspend fun createRoom(displayName: String, mode: JamMode): Result<String> =
        runCatching {
            if (!isConfigured) error(NOT_CONFIGURED)
            val uid = ensureSignedIn()
            val newRoomId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val expiresAt = now + ROOM_TTL_MS

            // A 6-character code is allocated by writing a claim and reading it
            // back. A collision is vanishingly rare and the verified retry keeps
            // the operation safe without depending on transaction callbacks.
            var allocatedCode: String? = null
            for (attempt in 0 until 8) {
                val candidate = JamCode.generate()
                val codeRef = database.getReference("codes/$candidate")
                val existing = codeRef.get().await()
                val existingExpiry = existing.child("expiresAt")
                    .getValue(Long::class.javaObjectType) ?: 0L
                if (existingExpiry > now) continue
                codeRef.setValue(
                    mapOf(
                        "roomId" to newRoomId,
                        "expiresAt" to expiresAt,
                        "hostName" to displayName,
                    )
                ).await()
                val verified = codeRef.get().await()
                    .child("roomId")
                    .getValue(String::class.java) == newRoomId
                if (verified) {
                    allocatedCode = candidate
                    break
                }
            }
            val code = allocatedCode
                ?: error("Could not allocate a Jam code, try again")

            val room = JamRoom(
                roomId = newRoomId,
                code = code,
                hostUid = uid,
                mode = mode.wire,
                createdAt = now,
                expiresAt = expiresAt,
                members = mapOf(
                    uid to JamMember(
                        uid = uid,
                        name = displayName,
                        joinedAt = now,
                        isHost = true,
                    )
                ),
            )
            database.getReference("rooms/$newRoomId")
                .setValue(JamFirebaseValue.encode(room))
                .await()

            attach(newRoomId, code, uid)
            code
        }.onFailure { _connection.value = JamConnectionState.Error(it.message ?: "Could not create Jam") }

    override suspend fun joinRoom(code: String, displayName: String): Result<Unit> =
        runCatching {
            if (!isConfigured) error(NOT_CONFIGURED)
            val normalized = JamCode.normalize(code)
            if (!JamCode.isValid(normalized)) error("Enter a valid 6-character Jam code")
            val uid = ensureSignedIn()

            val codeSnapshot = database.getReference("codes/$normalized").get().await()
            val targetRoomId = codeSnapshot.child("roomId").getValue(String::class.java)
                ?: error("No Jam found for $normalized")
            val expiresAt = codeSnapshot.child("expiresAt")
                .getValue(Long::class.javaObjectType) ?: 0L
            if (expiresAt in 1..System.currentTimeMillis()) error("That Jam has expired")

            val roomSnapshot = database.getReference("rooms/$targetRoomId").get().await()
            if (!roomSnapshot.exists()) error("That Jam has ended")
            if (roomSnapshot.child("members").childrenCount > MAX_PARTICIPANTS) {
                error("That Jam is full")
            }

            val now = System.currentTimeMillis()
            val existing = roomSnapshot.child("members").child(uid)
            val member = JamMember(
                uid = uid,
                name = displayName,
                joinedAt = existing.child("joinedAt")
                    .getValue(Long::class.javaObjectType) ?: now,
                isHost = existing.child("isHost").getValue(Boolean::class.javaObjectType) ?: false,
                isCoHost = existing.child("isCoHost").getValue(Boolean::class.javaObjectType) ?: false,
            )
            database.getReference("rooms/$targetRoomId/members/$uid")
                .setValue(JamFirebaseValue.encode(member))
                .await()

            attach(targetRoomId, normalized, uid)
        }.onFailure { _connection.value = JamConnectionState.Error(it.message ?: "Could not join Jam") }

    override suspend fun leaveRoom() {
        val uid = myUid
        val currentRoom = roomId
        if (uid != null && currentRoom != null) {
            runCatching {
                database.getReference("rooms/$currentRoom/members/$uid").removeValue().await()
            }
        }
        detach()
    }

    override suspend fun endRoom() {
        val currentRoom = roomId
        val code = roomCode
        val currentSession = _session.value
        if (currentRoom != null && currentSession?.isHost == true) {
            runCatching {
                database.getReference("rooms/$currentRoom").removeValue().await()
                code?.let { database.getReference("codes/$it").removeValue().await() }
            }
        }
        detach()
    }

    override suspend fun updatePlayback(playback: JamPlayback) {
        val currentRoom = roomId ?: return
        val uid = myUid ?: return
        runCatching {
            val value = JamFirebaseValue.encode(
                playback.copy(updatedAt = 0L, updatedBy = "", version = 0L)
            ).toMutableMap()
            value["updatedAt"] = ServerValue.TIMESTAMP
            value["updatedBy"] = uid
            value["version"] = ServerValue.increment(1L)
            database.getReference("rooms/$currentRoom/playback").setValue(value).await()
        }
    }

    override suspend fun addToQueue(item: JamQueueItem) {
        val currentRoom = roomId ?: return
        runCatching {
            database.getReference("rooms/$currentRoom/queue/${item.itemId}")
                .setValue(JamFirebaseValue.encode(item))
                .await()
        }
    }

    override suspend fun removeFromQueue(itemId: String) {
        val currentRoom = roomId ?: return
        runCatching {
            database.getReference("rooms/$currentRoom/queue/$itemId").removeValue().await()
            if (_session.value?.room?.currentItemId == itemId) {
                database.getReference("rooms/$currentRoom/currentItemId").removeValue().await()
            }
        }
    }

    override suspend fun voteSkip(itemId: String) {
        val currentRoom = roomId ?: return
        val uid = myUid ?: return
        runCatching {
            database.getReference("rooms/$currentRoom/votes/$itemId/$uid")
                .setValue(true)
                .await()
        }
    }

    override suspend fun publishLyrics(trackKey: String, lyrics: JamLyrics) {
        val currentRoom = roomId ?: return
        runCatching {
            database.getReference("rooms/$currentRoom/lyrics/$trackKey")
                .setValue(JamFirebaseValue.encode(lyrics))
                .await()
        }
    }

    override suspend fun setMode(mode: JamMode) {
        val currentRoom = roomId ?: return
        runCatching {
            database.getReference("rooms/$currentRoom/mode").setValue(mode.wire).await()
        }
    }

    override suspend fun transferHost(uid: String) {
        val currentRoom = roomId ?: return
        runCatching {
            database.getReference("rooms/$currentRoom/hostUid").setValue(uid).await()
            database.getReference("rooms/$currentRoom/members/$uid/isHost").setValue(true).await()
            myUid?.let { me ->
                database.getReference("rooms/$currentRoom/members/$me/isHost").setValue(false).await()
            }
        }
    }

    private suspend fun ensureSignedIn(): String {
        val current = auth.currentUser?.uid
        if (!current.isNullOrBlank()) {
            myUid = current
            return current
        }
        val result = auth.signInAnonymously().await()
        val uid = result.user?.uid ?: error("Firebase anonymous sign-in failed")
        myUid = uid
        return uid
    }

    private fun attach(targetRoomId: String, code: String, uid: String) {
        detach()
        roomId = targetRoomId
        roomCode = code
        myUid = uid
        _connection.value = JamConnectionState.Connecting
        bindServerClock()

        val memberRef = database.getReference("rooms/$targetRoomId/members/$uid")
        memberRef.onDisconnect().removeValue()

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    _session.value = null
                    _connection.value = JamConnectionState.Disconnected("Jam ended")
                    return
                }
                val room = JamFirebaseValue.decode<JamRoom>(snapshot.value)
                if (room == null) {
                    _connection.value = JamConnectionState.Error("Could not read the Jam")
                    return
                }
                if (room.hostUid == uid && !hostDisconnectBound) {
                    hostDisconnectBound = true
                    database.getReference("rooms/$targetRoomId/hostOnline")
                        .onDisconnect().setValue(false)
                }
                _session.value = room.toSession(uid)
                _connection.value = JamConnectionState.Connected
            }

            override fun onCancelled(error: DatabaseError) {
                _connection.value = JamConnectionState.Error(error.message)
            }
        }
        roomListener = listener
        database.getReference("rooms/$targetRoomId").addValueEventListener(listener)
    }

    private fun bindServerClock() {
        if (clockBound || !isConfigured) return
        clockBound = true
        runCatching {
            database.getReference(".info/serverTimeOffset")
                .addValueEventListener(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        _serverOffset.value = snapshot.getValue(Long::class.javaObjectType) ?: 0L
                    }

                    override fun onCancelled(error: DatabaseError) = Unit
                })
        }
    }

    private fun detach() {
        val currentRoom = roomId
        val uid = myUid
        roomListener?.let { listener ->
            currentRoom?.let { database.getReference("rooms/$it").removeEventListener(listener) }
        }
        roomListener = null
        if (currentRoom != null && uid != null) {
            runCatching {
                database.getReference("rooms/$currentRoom/members/$uid").onDisconnect().cancel()
                if (hostDisconnectBound) {
                    database.getReference("rooms/$currentRoom/hostOnline").onDisconnect().cancel()
                }
            }
        }
        hostDisconnectBound = false
        roomId = null
        roomCode = null
        _session.value = null
        _connection.value = JamConnectionState.Idle
    }

    private fun resolveApp(): FirebaseApp? {
        FirebaseApp.getApps(context).firstOrNull()?.let { return it }
        if (!Config.isValid) return null
        val options = FirebaseOptions.Builder()
            .setApplicationId(Config.appId)
            .setApiKey(Config.apiKey)
            .apply {
                if (Config.projectId.isNotBlank()) setProjectId(Config.projectId)
                if (Config.databaseUrl.isNotBlank()) setDatabaseUrl(Config.databaseUrl)
            }
            .build()
        return FirebaseApp.initializeApp(context, options)
    }

    private fun requireApp(): FirebaseApp =
        firebaseApp ?: error(NOT_CONFIGURED)
}
