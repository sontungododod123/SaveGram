package com.savegram.app.data.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.Platform
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class StoredAccount(
    val platform: Platform,
    val userId: String,
    val username: String,
    /** Raw "name=value; name=value" string taken from the login page. */
    val cookie: String,
    val active: Boolean,
    /** The site has said that this session is over. */
    val expired: Boolean = false,
)

/** Login sessions, encrypted with a key that never leaves the Android Keystore. Passwords are never seen by the app. */
@Singleton
class AccountStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.noBackupFilesDir, "accounts.bin")
    private val state by lazy { MutableStateFlow(load()) }

    /** First access decrypts a small file, so call it off the main thread. */
    val accounts: StateFlow<List<StoredAccount>> get() = state

    fun active(platform: Platform): StoredAccount? = state.value.find { it.platform == platform && it.active }

    @Synchronized
    fun save(account: StoredAccount) = set(
        state.value.filterNot { it.platform == account.platform && it.userId == account.userId }
            .map { if (it.platform == account.platform && account.active) it.copy(active = false) else it } + account,
    )

    /** The site asked the active account to log in again. */
    @Synchronized
    fun expire(platform: Platform) {
        val account = active(platform)?.takeUnless { it.expired } ?: return
        AppLog.d("accounts", "$platform session is over")
        val list = state.value.map { if (it === account) it.copy(expired = true) else it }
        // It is only a mark: where it cannot be stored, it still counts until the app ends.
        runCatching { set(list) }.onFailure { state.value = list }
    }

    @Synchronized
    fun remove(platform: Platform, userId: String) {
        val rest = state.value.filterNot { it.platform == platform && it.userId == userId }
        // Keep one account active per platform as long as there is one.
        val next = rest.firstOrNull { it.platform == platform }
        set(if (next == null || rest.any { it.platform == platform && it.active }) rest
            else rest.map { if (it === next) it.copy(active = true) else it })
    }

    private fun set(list: List<StoredAccount>) {
        val plain = Json.encodeToString(list).encodeToByteArray()
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val temp = File(file.path + ".tmp")
        temp.writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + cipher.doFinal(plain))
        check(temp.renameTo(file)) { "cannot store accounts" }
        state.value = list
    }

    private fun load(): List<StoredAccount> {
        if (!file.exists()) return emptyList()
        // The keystore of some phones refuses now and then. That must not log anybody out for good, so the file stays as it is.
        repeat(3) { attempt ->
            if (attempt > 0) Thread.sleep(150)
            runCatching { return decrypt() }.onFailure { AppLog.d("accounts", "cannot decrypt stored sessions", it) }
        }
        return emptyList()
    }

    private fun decrypt(): List<StoredAccount> {
        val raw = file.readBytes()
        val ivEnd = 1 + raw[0].toInt()
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, storedKey() ?: error("no key"), GCMParameterSpec(128, raw, 1, ivEnd - 1))
        return Json.decodeFromString(cipher.doFinal(raw, ivEnd, raw.size - ivEnd).decodeToString())
    }

    private fun storedKey() = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(ALIAS, null) as? SecretKey

    private fun key(): SecretKey {
        storedKey()?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "savegram_accounts"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
