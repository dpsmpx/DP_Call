// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.dpsmpx.dpcall.archive.PasswordKeyEnvelope
import com.dpsmpx.dpcall.archive.ArchiveGenerationLayout
import com.dpsmpx.dpcall.archive.ArchiveGenerationInventory
import com.dpsmpx.dpcall.archive.ArchiveRecoveryInventory
import com.dpsmpx.dpcall.archive.ArchiveStorageUsage
import com.dpsmpx.dpcall.archive.StagedArchiveBackup
import com.dpsmpx.dpcall.archive.ArchiveRestoreValidation
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Android platform adapter, not yet exposed to UI. Caller must obtain successful
 * system credential confirmation, then open; hardware/OS key authorization is also enforced.
 * No silent reset or password fallback for a credential-protected existing archive. */
class ArchiveKeyVault(context: Context) {
    private val app = context.applicationContext
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    private val base = File(app.noBackupFilesDir, "call-archive")
    private val layout=ArchiveGenerationLayout(base.toPath())
    // Pin key and records to the same generation for this vault instance.
    private val directory:File by lazy{layout.activeDirectory().toFile()}
    private val envelope:AtomicFile by lazy{AtomicFile(File(directory,"key-envelope"))}
    val archiveRoot: File get() = File(directory, "records")
    internal fun restoreParent():java.nio.file.Path{
        if(!base.exists()&&!base.mkdirs())throw IOException("Archive directory unavailable")
        return base.toPath()
    }

    /** Caller holds the archive writer mutex, has authenticated current archive,
     * and explicitly confirmed replacement. Old generation is never removed. */
    @Synchronized
    internal fun activateRestored(staged:StagedArchiveBackup,password:CharArray,guard:()->Unit){
        guard()
        val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
        try{
            ArchiveRestoreValidation.validate(staged.directory,SecretKeySpec(raw,"AES"),guard)
            guard()
            val wrapped=if(deviceIsSecure()){
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE,wrappingKey(create=true))
                cipher.updateAAD(DEVICE_AAD)
                val iv=cipher.iv
                check(iv.size==12)
                byteArrayOf(1)+iv+cipher.doFinal(raw)
            }else byteArrayOf(2)+PasswordKeyEnvelope.wrap(password,raw)
            guard()
            layout.activate(staged.directory,directory.toPath(),wrapped,guard)
        }finally{raw.fill(0)}
    }

    internal fun isCurrent():Boolean=layout.activeDirectory()==directory.toPath()
    internal fun generations(guard:()->Unit):ArchiveGenerationInventory=layout.inventory(guard)
    internal fun recoveryGenerations(guard:()->Unit):ArchiveRecoveryInventory=layout.recoveryInventory(guard)
    internal fun totalStorage(guard:()->Unit):ArchiveStorageUsage=layout.totalStorage(guard)
    internal fun recoveryDeviceAllowed(confirmed:Boolean):Boolean=
        if(deviceIsSecure())confirmed&&!keyguard.isDeviceLocked else !confirmed

    @Synchronized
    internal fun recoverGeneration(id:String,plan:ArchiveRecoveryInventory,password:CharArray?,
                                   confirmed:Boolean,guard:()->Unit,beforeSwitch:()->Unit){
        val check={guard();if(!recoveryDeviceAllowed(confirmed))throw SecurityException("Recovery authorization revoked")}
        check()
        layout.recoverTo(id,plan,check){target->
            validateTarget(target,password,check)
            check()
            beforeSwitch()
            check()
        }
    }

    /** Current foreground authentication and explicit target confirmation are required.
     * Target password is independent of the current archive password. */
    @Synchronized
    internal fun switchGeneration(id:String,password:CharArray?,guard:()->Unit,beforeSwitch:()->Unit){
        guard()
        layout.switchTo(id,directory.toPath(),guard){target->
            validateTarget(target,password,guard)
            guard()
            beforeSwitch()
            guard()
        }
    }
    private fun validateTarget(target:java.nio.file.Path,password:CharArray?,guard:()->Unit){
            val bytes=readEnvelope(AtomicFile(File(target.toFile(),"key-envelope")))
            val key=when(bytes[0].toInt()){
                1->{
                    check(deviceIsSecure())
                    decryptDevice(bytes)
                }
                2->{
                    check(bytes.size==1+PasswordKeyEnvelope.ENVELOPE_SIZE)
                    asDataKey(PasswordKeyEnvelope.unwrap(requireNotNull(password),bytes.copyOfRange(1,bytes.size)))
                }
                else->throw IOException("Unknown archive key format")
            }
            ArchiveRestoreValidation.validate(target.resolve("records"),key,guard)
            guard()
    }

    enum class Mode { NOT_INITIALIZED, DEVICE, PASSWORD }
    private val store: KeyStore get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun deviceIsSecure(): Boolean = keyguard.isDeviceSecure

    @Suppress("DEPRECATION")
    fun confirmationIntent(title: String): Intent? =
        if (deviceIsSecure()) keyguard.createConfirmDeviceCredentialIntent(title, null) else null

    @Synchronized
    fun mode(): Mode {
        if (!envelope.baseFile.exists() && !File(envelope.baseFile.path + ".bak").exists()) return Mode.NOT_INITIALIZED
        return when (readEnvelope()[0].toInt()) {
            1 -> Mode.DEVICE
            2 -> Mode.PASSWORD
            else -> throw IOException("Unknown archive key format")
        }
    }

    /** Requires a recent device-auth token. Call on an IO dispatcher after successful UI auth. */
    @Synchronized
    fun initializeDevice(): SecretKey {
        check(deviceIsSecure())
        checkUninitialized()
        val key = wrappingKey(create = true)
        val data = ByteArray(32).also(SecureRandom()::nextBytes)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            // AndroidKeyStore must generate the nonce, never provide an encryption IV.
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(DEVICE_AAD)
            val iv = cipher.iv
            check(iv.size == 12)
            writeEnvelope(byteArrayOf(1) + iv + cipher.doFinal(data))
            return SecretKeySpec(data, "AES")
        } finally { data.fill(0) }
    }

    @Synchronized
    fun openDevice(): SecretKey {
        check(deviceIsSecure())
        return decryptDevice(readEnvelope())
    }
    private fun decryptDevice(bytes:ByteArray):SecretKey{
        check(bytes.size == 61 && bytes[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(create = false), GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
        cipher.updateAAD(DEVICE_AAD)
        return asDataKey(cipher.doFinal(bytes.copyOfRange(13, bytes.size)))
    }

    /** Password path only on devices without secure lock; UI must confirm password and rate-limit. */
    @Synchronized
    fun initializePassword(password: CharArray): SecretKey {
        check(!deviceIsSecure())
        checkUninitialized()
        val raw = ByteArray(32).also(SecureRandom()::nextBytes)
        try {
            writeEnvelope(byteArrayOf(2) + PasswordKeyEnvelope.wrap(password, raw))
            return SecretKeySpec(raw, "AES")
        } finally { raw.fill(0) }
    }

    @Synchronized
    fun openPassword(password: CharArray): SecretKey {
        val bytes = readEnvelope()
        check(bytes.size == 1 + PasswordKeyEnvelope.ENVELOPE_SIZE && bytes[0] == 2.toByte())
        // Existing password envelope may be recovered after device-lock changes.
        // UI must additionally authenticate to device lock if now enabled, before calling.
        return asDataKey(PasswordKeyEnvelope.unwrap(password, bytes.copyOfRange(1, bytes.size)))
    }

    private fun checkUninitialized() {
        check(mode() == Mode.NOT_INITIALIZED)
        // Missing key must never be treated as permission to overwrite an existing archive.
        check(!archiveRoot.exists() || archiveRoot.list()?.isEmpty() == true)
    }

    private fun wrappingKey(create: Boolean): SecretKey {
        val ks = store
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "Archive wrapping key unavailable" }
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(900, KeyProperties.AUTH_DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(900)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(builder.build()) }.generateKey()
    }

    private fun readEnvelope(source:AtomicFile=envelope): ByteArray = source.openRead().use {
        val data = ByteArray(128)
        var used = 0
        while (used < data.size) {
            val n = it.read(data, used, data.size - used)
            if (n <= 0) break
            used += n
        }
        if (used == 0 || it.read() != -1) throw IOException("Invalid key envelope")
        data.copyOf(used)
    }

    private fun writeEnvelope(bytes: ByteArray) {
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Archive directory unavailable")
        val out = envelope.startWrite()
        try {
            out.write(bytes)
            envelope.finishWrite(out)
        } catch (e: Exception) {
            envelope.failWrite(out)
            throw e
        }
    }

    private fun asDataKey(raw: ByteArray): SecretKey = try {
        require(raw.size == 32)
        SecretKeySpec(raw, "AES")
    } finally { raw.fill(0) }

    companion object {
        private const val ALIAS = "dpcall.archive.wrap.v1"
        private val DEVICE_AAD = "DPCall:archive-device-key:v1".toByteArray(Charsets.UTF_8)
    }
}
