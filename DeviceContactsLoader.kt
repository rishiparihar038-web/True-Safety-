package com.truesafety.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.truesafety.app.model.CallerContact
import com.truesafety.app.model.RiskStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DeviceContactsLoader {
    suspend fun loadRealContacts(context: Context, limit: Int = 100): List<CallerContact> = withContext(Dispatchers.IO) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@withContext emptyList()

        val result = mutableListOf<CallerContact>()
        val seen = mutableSetOf<String>()
        try {
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )
            cursor?.use { c ->
                val idIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext() && result.size < limit) {
                    val name = c.getString(nameIdx)?.trim().orEmpty()
                    val num = c.getString(numIdx)?.trim().orEmpty()
                    if (name.isNotEmpty() && num.isNotEmpty() && seen.add(num)) {
                        result.add(
                            CallerContact(
                                id = c.getString(idIdx) ?: num,
                                name = name,
                                phoneNumber = num,
                                city = IndianNumberClassifier.getOriginTag(num),
                                status = RiskStatus.SAFE,
                                isVerifiedSafe = true
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore provider errors gracefully
        }
        result
    }
}
