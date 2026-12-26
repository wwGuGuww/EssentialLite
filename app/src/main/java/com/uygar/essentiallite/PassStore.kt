package com.uygar.essentiallite

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Kayıtlı şifreler. Telefonda Android Keystore anahtarlı şifreli tercihlerde durur.
 * İsteğe bağlı bulut kopyası: kullanıcının seçtiği dosyaya (ör. Google Drive) kurtarma parolasından türetilen
 * anahtarla AES-256-GCM şifreli yazılır; her değişiklikte yenilenir. Telefon kaybolsa da dosya + parola yeter.
 *
 * Dosya biçimi: "DMP1" (4) + tuz (16) + iv (12) + şifreli JSON.
 */
object PassStore {
    class Item(val id: Long, val name: String, val type: String, val login: String, val password: String)

    class BadPassword : Exception()

    private const val KEY_ITEMS = "pass_items"
    private const val KEY_KEY = "pass_key"
    private const val KEY_SALT = "pass_salt"
    private const val URI = "pass_uri"
    private const val MAGIC = "DMP1"
    private const val ITER = 310_000
    private val rnd = SecureRandom()

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("essentiallite_prefs", Context.MODE_PRIVATE)

    private fun toJson(list: List<Item>) = JSONArray().apply {
        list.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("type", it.type).put("login", it.login).put("password", it.password)) }
    }.toString()

    private fun fromJson(s: String): List<Item> {
        val a = JSONArray(s)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Item(o.getLong("id"), o.optString("name"), o.optString("type", "other"), o.optString("login"), o.getString("password"))
        }
    }

    fun list(ctx: Context): List<Item> =
        Settings.secretGet(ctx, KEY_ITEMS)?.let { runCatching { fromJson(it) }.getOrNull() } ?: emptyList()

    private fun save(ctx: Context, items: List<Item>): Boolean = Settings.secretPut(ctx, KEY_ITEMS, toJson(items.sortedByDescending { it.id }))

    fun add(ctx: Context, name: String, type: String, login: String, password: String): Boolean =
        save(ctx, list(ctx) + Item(System.currentTimeMillis(), name.trim(), type, login.trim(), password))

    fun remove(ctx: Context, id: Long): Boolean = save(ctx, list(ctx).filter { it.id != id })

    // --- Bulut kopyası ---

    fun hasCopy(ctx: Context) = prefs(ctx).getString(URI, null) != null

    /** Son başarılı yazma zamanı; 0 ise henüz yazılamadı. */
    fun copiedAt(ctx: Context) = prefs(ctx).getLong("pass_copied_at", 0L)

    fun copyFailed(ctx: Context) = prefs(ctx).getBoolean("pass_copy_failed", false)

    private fun derive(pw: CharArray, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw, salt, ITER, 256)).encoded

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }

    private fun remember(ctx: Context, uri: Uri, key: ByteArray, salt: ByteArray): Boolean {
        if (!Settings.secretPut(ctx, KEY_KEY, b64(key)) || !Settings.secretPut(ctx, KEY_SALT, b64(salt))) return false
        prefs(ctx).edit().putString(URI, uri.toString()).apply()
        return true
    }

    /** Yeni bir kopya dosyası kurar ve ilk kez yazar. */
    fun setUp(ctx: Context, uri: Uri, pw: CharArray): Boolean {
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        return remember(ctx, uri, derive(pw, salt), salt) && sync(ctx)
    }

    /** Kayıtları kopya dosyasına yazar. Kopya kurulmadıysa false. */
    @Synchronized
    fun sync(ctx: Context): Boolean {
        val uri = prefs(ctx).getString(URI, null)?.let { Uri.parse(it) } ?: return false
        val ok = runCatching {
            val key = unb64(Settings.secretGet(ctx, KEY_KEY)!!)
            val salt = unb64(Settings.secretGet(ctx, KEY_SALT)!!)
            val iv = ByteArray(12).also { rnd.nextBytes(it) }
            val body = cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(toJson(list(ctx)).toByteArray())
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use {
                it.write(MAGIC.toByteArray()); it.write(salt); it.write(iv); it.write(body)
            }
        }.onFailure { AppLog.e(ctx, "passwords", it) }.isSuccess
        prefs(ctx).edit().putBoolean("pass_copy_failed", !ok).apply {
            if (ok) putLong("pass_copied_at", System.currentTimeMillis())
        }.apply()
        return ok
    }

    /** Kopya dosyasını açar, eksik kayıtları ekler ve bundan sonra o dosyayı günceller. Eklenen sayıyı döndürür. */
    fun restore(ctx: Context, uri: Uri, pw: CharArray): Int {
        val all = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        require(all.size > 48 && String(all, 0, 4) == MAGIC) { "not a password copy" }
        val salt = all.copyOfRange(4, 20)
        val key = derive(pw, salt)
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, key, all.copyOfRange(20, 32)).doFinal(all, 32, all.size - 32)
        } catch (e: Exception) { throw BadPassword() }
        val mine = list(ctx)
        val new = fromJson(String(plain)).filter { r -> mine.none { it.id == r.id } }
        check(save(ctx, mine + new))
        check(remember(ctx, uri, key, salt))
        sync(ctx)
        return new.size
    }
}
