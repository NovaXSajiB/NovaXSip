package com.example.data.repository

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.data.model.CallDirection
import com.example.data.model.CallMode
import com.example.data.model.DeviceContact
import com.example.data.model.SimSlotInfo
import com.example.data.model.UnifiedCallLogItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DeviceTelecomRepository(private val context: Context) {

    fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    fun isDefaultDialer(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_DIALER)) return true
            }
        }
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        return telecomManager?.defaultDialerPackage == context.packageName
    }

    fun createDefaultDialerIntent(): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                return roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
            }
        }
        return Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
            putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun loadAvailableSims(): List<SimSlotInfo> = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.READ_PHONE_STATE)) {
            return@withContext emptyList()
        }
        val result = mutableListOf<SimSlotInfo>()
        runCatching {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

            val subs = subManager?.activeSubscriptionInfoList
                .orEmpty()
                .sortedBy { it.simSlotIndex }
            val handles = telecomManager?.callCapablePhoneAccounts.orEmpty()

            val usedSubIds = HashSet<Int>()

            fun resolveSubForHandle(
                handle: PhoneAccountHandle,
                phoneAccount: PhoneAccount?
            ): SubscriptionInfo? {
                // 1. Authoritative platform mapping on Android 11+ (API 30+)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && telephonyManager != null) {
                    val resolvedSubId = runCatching { telephonyManager.getSubscriptionId(handle) }
                        .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                    if (resolvedSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && resolvedSubId >= 0) {
                        subs.firstOrNull { it.subscriptionId == resolvedSubId }?.let { return it }
                    }
                }

                val handleId = handle.id.trim()
                // 2. Exact subscriptionId match (avoid substring like "1" inside "898801...")
                subs.firstOrNull { sub ->
                    sub.subscriptionId !in usedSubIds && handleId == sub.subscriptionId.toString()
                }?.let { return it }

                // 3. Valid non-empty ICCID match (at least 6 chars so redacted "" never matches!)
                subs.firstOrNull { sub ->
                    val icc = sub.iccId?.trim().orEmpty()
                    sub.subscriptionId !in usedSubIds &&
                        icc.length >= 6 &&
                        handleId.contains(icc, ignoreCase = true)
                }?.let { return it }

                // 4. Non-blank carrier/label match
                val label = phoneAccount?.label?.toString()?.trim().orEmpty()
                if (label.isNotBlank()) {
                    subs.firstOrNull { sub ->
                        val carrier = sub.carrierName?.toString()?.trim().orEmpty()
                        val disp = sub.displayName?.toString()?.trim().orEmpty()
                        sub.subscriptionId !in usedSubIds && (
                            (carrier.isNotBlank() && (carrier.equals(label, true) || label.contains(carrier, true) || carrier.contains(label, true))) ||
                                (disp.isNotBlank() && (disp.equals(label, true) || label.contains(disp, true)))
                            )
                    }?.let { return it }
                }

                // 5. Fallback to next unused active SIM slot in slot order
                return subs.firstOrNull { it.subscriptionId !in usedSubIds }
            }

            fun resolveNumber(sub: SubscriptionInfo?, phoneAccount: PhoneAccount?): String? {
                if (sub != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        hasPermission(Manifest.permission.READ_PHONE_NUMBERS)
                    ) {
                        val api33Num = runCatching { subManager?.getPhoneNumber(sub.subscriptionId) }
                            .getOrNull()?.trim()
                        if (!api33Num.isNullOrBlank()) return api33Num
                    }
                    @Suppress("DEPRECATION")
                    val legacyNum = sub.number?.trim()
                    if (!legacyNum.isNullOrBlank()) return legacyNum
                }
                return phoneAccount?.address?.schemeSpecificPart?.trim()?.takeIf { it.isNotBlank() }
            }

            fun pickBestOperatorName(
                slotIndex: Int,
                sub: SubscriptionInfo?,
                phoneAccount: PhoneAccount?
            ): Pair<String, String> {
                val subCarrier = sub?.carrierName?.toString()?.trim().orEmpty()
                val subDisplay = sub?.displayName?.toString()?.trim().orEmpty()
                val accountLabel = phoneAccount?.label?.toString()?.trim().orEmpty()

                val carrier = subCarrier.ifBlank { accountLabel.ifBlank { subDisplay.ifBlank { "SIM ${slotIndex + 1}" } } }
                val isGenericDisplay = subDisplay.isBlank() ||
                    subDisplay.equals("SIM ${slotIndex + 1}", ignoreCase = true) ||
                    subDisplay.equals("Card ${slotIndex + 1}", ignoreCase = true)
                val display = when {
                    !isGenericDisplay -> subDisplay
                    carrier.isNotBlank() -> carrier
                    accountLabel.isNotBlank() -> accountLabel
                    else -> "SIM ${slotIndex + 1}"
                }
                return display to carrier
            }

            if (handles.isNotEmpty()) {
                handles.forEachIndexed { idx, handle ->
                    val phoneAccount = runCatching { telecomManager?.getPhoneAccount(handle) }.getOrNull()
                    val matchingSub = resolveSubForHandle(handle, phoneAccount)
                    if (matchingSub != null) {
                        usedSubIds.add(matchingSub.subscriptionId)
                    }

                    val slotIndex = matchingSub?.simSlotIndex ?: idx
                    val (display, carrier) = pickBestOperatorName(slotIndex, matchingSub, phoneAccount)
                    val number = resolveNumber(matchingSub, phoneAccount)

                    // Avoid adding duplicate entries for the same physical slot
                    if (result.none { it.slotIndex == slotIndex }) {
                        result.add(
                            SimSlotInfo(
                                slotIndex = slotIndex,
                                displayName = display,
                                carrierName = carrier,
                                phoneNumber = number,
                                handleId = handle.id,
                                accountHandle = handle
                            )
                        )
                    }
                }
            }

            // Include any active SubscriptionInfo not covered by callCapablePhoneAccounts
            subs.forEach { sub ->
                if (result.none { it.slotIndex == sub.simSlotIndex }) {
                    val (display, carrier) = pickBestOperatorName(sub.simSlotIndex, sub, null)
                    val number = resolveNumber(sub, null)
                    result.add(
                        SimSlotInfo(
                            slotIndex = sub.simSlotIndex,
                            displayName = display,
                            carrierName = carrier,
                            phoneNumber = number,
                            handleId = sub.subscriptionId.toString(),
                            accountHandle = null
                        )
                    )
                }
            }
        }
        result.sortedBy { it.slotIndex }
    }

    suspend fun loadDeviceContacts(): List<DeviceContact> = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            return@withContext emptyList()
        }
        val contacts = mutableListOf<DeviceContact>()
        val seen = HashSet<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone._ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.PHOTO_URI
        )
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val photoIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.PHOTO_URI)
                while (cursor.moveToNext()) {
                    val id = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    val photo = cursor.getString(photoIdx)
                    val normalizedKey = "${name.lowercase()}_${number.filter { it.isDigit() || it == '+' }}"
                    if (number.isNotBlank() && seen.add(normalizedKey)) {
                        contacts.add(
                            DeviceContact(
                                id = id,
                                name = name.ifBlank { number },
                                phoneNumber = number,
                                photoUri = photo
                            )
                        )
                    }
                }
            }
        }
        contacts
    }

    suspend fun loadSystemRegularCallLogs(limit: Int = 100): List<UnifiedCallLogItem> = withContext(Dispatchers.IO) {
        if (!hasPermission(Manifest.permission.READ_CALL_LOG)) {
            return@withContext emptyList()
        }
        val items = mutableListOf<UnifiedCallLogItem>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
                val numIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                val nameIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                val typeIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)
                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    val id = cursor.getString(idIdx) ?: continue
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    val name = cursor.getString(nameIdx)?.trim()
                    val type = cursor.getInt(typeIdx)
                    val date = cursor.getLong(dateIdx)
                    val duration = cursor.getInt(durIdx)
                    val direction = when (type) {
                        CallLog.Calls.INCOMING_TYPE -> CallDirection.INCOMING
                        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> CallDirection.MISSED
                        else -> CallDirection.OUTGOING
                    }
                    if (number.isNotBlank()) {
                        items.add(
                            UnifiedCallLogItem(
                                id = "sys_$id",
                                phoneNumber = number,
                                displayName = name?.takeIf { it.isNotBlank() },
                                callMode = CallMode.REGULAR,
                                direction = direction,
                                timestampMillis = date,
                                durationSeconds = duration,
                                isDeviceSystemLog = true
                            )
                        )
                        count++
                    }
                }
            }
        }
        items
    }

    @SuppressLint("MissingPermission")
    fun placeCarrierCall(phoneNumber: String, simSlot: SimSlotInfo? = null): Boolean {
        val cleanNumber = phoneNumber.trim()
            .removePrefix("sip:")
            .substringBefore("@")
            .trim()
        if (cleanNumber.isBlank()) return false

        val callUri = Uri.parse("tel:${Uri.encode(cleanNumber)}")
        val canDirectCall = hasPermission(Manifest.permission.CALL_PHONE)

        if (canDirectCall) {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (telecomManager != null) {
                val extras = Bundle().apply {
                    simSlot?.accountHandle?.let { handle ->
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    }
                }
                val placed = runCatching {
                    telecomManager.placeCall(callUri, extras)
                    true
                }.getOrDefault(false)
                if (placed) return true
            }
        }

        val action = if (canDirectCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, callUri).apply {
            simSlot?.accountHandle?.let { handle ->
                putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openSmsComposer(phoneNumber: String, messageBody: String? = null): Boolean {
        val cleanNumber = phoneNumber.trim()
            .removePrefix("sip:")
            .substringBefore("@")
            .trim()
        if (cleanNumber.isBlank()) return false

        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(cleanNumber)}")).apply {
            if (!messageBody.isNullOrBlank()) {
                putExtra("sms_body", messageBody)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
