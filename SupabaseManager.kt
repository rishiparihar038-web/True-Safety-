package com.truesafety.app.data

import com.truesafety.app.config.AppConfig
import com.truesafety.app.model.FamilyMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class CallerLookupResult(
    val classification: String,
    val reportCount: Int,
    val confidenceScore: Int,
    val displayName: String = ""
)

data class AuthResult(
    val success: Boolean,
    val accessToken: String = "",
    val userId: String = "",
    val message: String = ""
)

object SupabaseManager {

    val isConfigured: Boolean
        get() = !AppConfig.SUPABASE_URL.contains("YOUR_PROJECT_ID") &&
            !AppConfig.SUPABASE_ANON_KEY.contains("YOUR_SUPABASE")

    suspend fun signInWithEmail(email: String, password: String): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext AuthResult(false, message = "Supabase not configured")
        return@withContext try {
            val url = URL("${AppConfig.SUPABASE_URL}/auth/v1/token?grant_type=password")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Content-Type", "application/json")
            }
            val body = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val resp = JSONObject(stream.bufferedReader().readText())
            if (conn.responseCode in 200..299) {
                AuthResult(
                    success = true,
                    accessToken = resp.optString("access_token"),
                    userId = resp.optJSONObject("user")?.optString("id") ?: "",
                    message = "Signed in successfully"
                )
            } else {
                AuthResult(false, message = resp.optString("error_description", resp.optString("msg", "Sign in failed")))
            }
        } catch (e: Exception) {
            AuthResult(false, message = "Network unavailable: ${e.localizedMessage}")
        }
    }

    suspend fun signUpWithEmail(email: String, password: String): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext AuthResult(false, message = "Supabase not configured")
        return@withContext try {
            val url = URL("${AppConfig.SUPABASE_URL}/auth/v1/signup")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Content-Type", "application/json")
            }
            val body = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val resp = JSONObject(stream.bufferedReader().readText())
            if (conn.responseCode in 200..299) {
                AuthResult(
                    success = true,
                    accessToken = resp.optString("access_token"),
                    userId = resp.optJSONObject("user")?.optString("id") ?: "",
                    message = "Account created"
                )
            } else {
                AuthResult(false, message = resp.optString("msg", "Sign up failed"))
            }
        } catch (e: Exception) {
            AuthResult(false, message = "Network error: ${e.localizedMessage}")
        }
    }

    suspend fun lookupCallerStatus(phoneNumber: String): CallerLookupResult = withContext(Dispatchers.IO) {
        if (phoneNumber.isBlank()) return@withContext CallerLookupResult("UNKNOWN", 0, 0)
        IndianNumberClassifier.classifyOfficialIndianNumber(phoneNumber)?.let { return@withContext it }
        if (!isConfigured) {
            return@withContext IndianNumberClassifier.classifyPromotionalPrefix(phoneNumber)
                ?: CallerLookupResult("UNKNOWN", 0, 0)
        }
        return@withContext try {
            val encoded = URLEncoder.encode(phoneNumber.trim(), "UTF-8")
            val url = URL("${AppConfig.SUPABASE_URL}/rest/v1/fraud_numbers?phone_number=eq.$encoded&select=classification,unique_report_count,confidence_score")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer ${AppConfig.SUPABASE_ANON_KEY}")
                connectTimeout = 4000
                readTimeout = 4000
            }
            if (conn.responseCode !in 200..299) return@withContext CallerLookupResult("UNKNOWN", 0, 0)
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            val contactName = lookupPublicContactName(encoded)
            if (arr.length() > 0) {
                val obj = arr.getJSONObject(0)
                CallerLookupResult(
                    classification = obj.optString("classification", "UNKNOWN"),
                    reportCount = obj.optInt("unique_report_count", 0),
                    confidenceScore = obj.optInt("confidence_score", 0),
                    displayName = contactName
                )
            } else {
                val promo = IndianNumberClassifier.classifyPromotionalPrefix(phoneNumber)
                if (promo != null) promo.copy(displayName = contactName)
                else CallerLookupResult("UNKNOWN", 0, 0, displayName = contactName)
            }
        } catch (_: Exception) {
            CallerLookupResult("UNKNOWN", 0, 0)
        }
    }

    suspend fun submitFraudReport(phoneNumber: String, reason: String, userJwt: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured || userJwt.isBlank()) return@withContext false
        return@withContext try {
            val url = URL("${AppConfig.SUPABASE_URL}/rest/v1/rpc/submit_fraud_report")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $userJwt")
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = JSONObject().apply {
                put("p_phone", phoneNumber.trim())
                put("p_reason", reason.trim())
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray()) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    suspend fun registerUserProfile(phoneNumber: String, fullName: String, userJwt: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured || userJwt.isBlank()) return@withContext false
        return@withContext try {
            val url = URL("${AppConfig.SUPABASE_URL}/rest/v1/rpc/register_user_profile")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $userJwt")
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = JSONObject().apply {
                put("p_phone", phoneNumber.trim())
                put("p_full_name", fullName.trim())
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray()) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    suspend fun addFamilyMember(ownerId: String, name: String, phone: String, consentGranted: Boolean, userJwt: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured || userJwt.isBlank() || !consentGranted) return@withContext false
        return@withContext try {
            val url = URL("${AppConfig.SUPABASE_URL}/rest/v1/family_members")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $userJwt")
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = JSONObject().apply {
                put("owner_id", ownerId)
                put("member_name", name.trim())
                put("member_phone", phone.trim())
                put("consent_granted", true)
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray()) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    suspend fun fetchFamilyMembers(userJwt: String): List<FamilyMember> = withContext(Dispatchers.IO) {
        if (!isConfigured || userJwt.isBlank()) return@withContext emptyList()
        return@withContext try {
            val url = URL("${AppConfig.SUPABASE_URL}/rest/v1/family_members?select=id,member_name,member_phone,consent_granted")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $userJwt")
            }
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                FamilyMember(
                    id = o.optString("id"),
                    name = o.optString("member_name"),
                    phone = o.optString("member_phone"),
                    consentGranted = o.optBoolean("consent_granted", false)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun deleteMyUserData(userJwt: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured || userJwt.isBlank()) return@withContext false
        return@withContext try {
            val url = URL("${AppConfig.SUPABASE_URL}/rest/v1/rpc/delete_my_user_data")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("apikey", AppConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $userJwt")
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write("{}".toByteArray()) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }
}
