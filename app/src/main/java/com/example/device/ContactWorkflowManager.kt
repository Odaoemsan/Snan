package com.example.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.core.model.ContactMatch
import com.example.core.model.PendingActionType
import com.example.core.model.PendingConfirmation
import java.net.URLEncoder

/**
 * Contacts lookup and safe, user-confirmed calling / messaging workflows.
 * Uses zero-permission system intents (ACTION_DIAL / ACTION_SENDTO / wa.me)
 * instead of silent restricted SEND_SMS or CALL_PHONE permissions.
 */
class ContactWorkflowManager(private val context: Context) {

    fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun searchContacts(query: String, limit: Int = 5): List<ContactMatch> {
        if (!hasContactsPermission() || query.isBlank()) return emptyList()
        val trimmed = query.trim()
        val results = mutableListOf<ContactMatch>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$trimmed%")

        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && results.size < limit) {
                    val id = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    if (name.isNotBlank() && num.isNotBlank() && results.none { it.phoneNumber == num }) {
                        results.add(ContactMatch(id, name, num))
                    }
                }
            }
        }
        return results
    }

    fun executeConfirmedAction(action: PendingConfirmation): Result<String> {
        val cleanNumber = action.phoneNumber.replace(Regex("[^+0-9]"), "")
        if (cleanNumber.isBlank()) {
            return Result.failure(IllegalArgumentException("رقم الهاتف غير صالح."))
        }
        return when (action.type) {
            PendingActionType.CALL -> runCatching {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanNumber"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "تمام، فتحتلك شاشة الاتصال بـ ${action.contactName}."
            }
            PendingActionType.SMS -> runCatching {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$cleanNumber")).apply {
                    putExtra("sms_body", action.messageBody)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "جهّزتلك الرسالة بتطبيق الرسائل لإرسالها لـ ${action.contactName}."
            }
            PendingActionType.WHATSAPP -> runCatching {
                val digitsOnly = cleanNumber.removePrefix("+")
                val encoded = URLEncoder.encode(action.messageBody, "UTF-8")
                val uri = Uri.parse("https://wa.me/$digitsOnly?text=$encoded")
                val intent = Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "فتحتلك واتساب مع مسودة الرسالة لـ ${action.contactName}."
            }
        }
    }
}
