package com.truesafety.app

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.truesafety.app.billing.BillingManager
import com.truesafety.app.data.*
import com.truesafety.app.model.*
import com.truesafety.app.security.MasterSecurityPro
import com.google.android.gms.ads.MobileAds
import com.truesafety.app.ui.AdMobBanner
import com.truesafety.app.ui.PolicyActivity
import kotlinx.coroutines.launch

class MainActivity : androidx.fragment.app.FragmentActivity() {
    private lateinit var billingManager: BillingManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MasterSecurityPro.ensureKeystoreKey()
        val prefs = MasterSecurityPro.getEncryptedPrefs(this)
        if (!prefs.getBoolean("policy_accepted", false)) {
            startActivity(Intent(this, PolicyActivity::class.java))
            finish()
            return
        }
        val audit = MasterSecurityPro.runAudit(this)
        MobileAds.initialize(this) {}
        billingManager = BillingManager(this).apply { connectAndQuery() }

        val lightColors = lightColorScheme(
            primary = Color(0xFF0066FF),
            onPrimary = Color.White,
            background = Color.White,
            onBackground = Color(0xFF0F172A),
            surface = Color.White,
            onSurface = Color(0xFF0F172A),
            surfaceVariant = Color(0xFFF8FAFC),
            onSurfaceVariant = Color(0xFF475569)
        )

        setContent {
            MaterialTheme(colorScheme = lightColors) {
                TrueSafetyAppRoot(
                    activity = this,
                    hasSecurityRisk = audit.hasRisk,
                    billingManager = billingManager
                )
            }
        }
    }

    override fun onDestroy() {
        if (::billingManager.isInitialized) billingManager.destroy()
        super.onDestroy()
    }
}

@Composable
fun TrueSafetyAppRoot(
    activity: androidx.fragment.app.FragmentActivity,
    hasSecurityRisk: Boolean,
    billingManager: BillingManager
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { MasterSecurityPro.getEncryptedPrefs(context) }
    val subState by billingManager.state.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=History,1=Inbox,2=Dialer,3=Protect,4=More
    var subScreen by remember { mutableStateOf("MAIN") } // MAIN, AUTH, DIGITAL_ARREST, FAMILY, PREMIUM, SETTINGS, PRIVACY, HELP, PROFILE, NOTIFS
    var search by remember { mutableStateOf("") }
    var dialNumber by remember { mutableStateOf("") }
    var smsFilter by remember { mutableStateOf("ALL") }
    var linkInput by remember { mutableStateOf("") }
    var linkScanMsg by remember { mutableStateOf<String?>(null) }
    var liveLookupStatus by remember { mutableStateOf<String?>(null) }
    var selectedContact by remember { mutableStateOf<CallerContact?>(null) }

    // Persistent settings
    var settings by remember {
        mutableStateOf(
            UserSettings(
                callerIdEnabled = prefs.getBoolean("caller_id_enabled", true),
                autoFraudProtection = prefs.getBoolean("auto_fraud_protection", true),
                afterCallPopupEnabled = prefs.getBoolean("after_call_popup_enabled", true),
                smsProtectionEnabled = prefs.getBoolean("sms_protection_enabled", true),
                digitalArrestAlerts = prefs.getBoolean("digital_arrest_alerts", true),
                seniorCitizenMode = prefs.getBoolean("senior_mode", false),
                notificationsEnabled = prefs.getBoolean("notifs_enabled", true),
                familyProtectionEnabled = prefs.getBoolean("family_enabled", true)
            )
        )
    }

    // Auth & Onboarding
    var userJwt by remember { mutableStateOf(prefs.getString("user_jwt", "") ?: "") }
    var userId by remember { mutableStateOf(prefs.getString("user_id", "") ?: "") }
    var userName by remember { mutableStateOf(prefs.getString("user_name", "") ?: "") }
    var userPhone by remember { mutableStateOf(prefs.getString("user_phone", SimNumberHelper.detectSimPhoneNumber(context)) ?: "") }
    var showOnboarding by remember { mutableStateOf(userName.isBlank()) }

    val remoteAppRisk = remember { FraudProtectionEngine.scanInstalledRemoteApps(context) }
    var localBlocklist by remember { mutableStateOf(MasterSecurityPro.loadEncryptedBlocklist(context)) }
    var familyMembers by remember { mutableStateOf(listOf<FamilyMember>()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.all { it }
        Toast.makeText(context, if (granted) "Permissions granted" else "Permission denied", Toast.LENGTH_SHORT).show()
        scope.launch {
            val realList = DeviceContactsLoader.loadRealContacts(context)
            calls.clear()
            calls.addAll(realList)
        }
    }

    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Toast.makeText(context, "Call Screening setting updated", Toast.LENGTH_SHORT).show()
    }

    val calls = remember { mutableStateListOf<CallerContact>() }
    var contactsLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(subState.isPremiumActive) {
        prefs.edit().putBoolean("is_premium_active", subState.isPremiumActive).apply()
    }

    LaunchedEffect(Unit) {
        val realList = DeviceContactsLoader.loadRealContacts(context)
        calls.clear()
        calls.addAll(realList)
        contactsLoaded = true

        if (!prefs.getBoolean("initial_setup_prompted", false)) {
            prefs.edit().putBoolean("initial_setup_prompted", true).apply()
            val perms = mutableListOf(
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_PHONE_NUMBERS
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionLauncher.launch(perms.toTypedArray())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && !rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                }
            }
        }
    }

    val notifications = remember {
        listOf(
            SecurityNotification("n1", "Digital Arrest Warning", "Police/CBI never conduct video-call arrests.", "Today", true),
            SecurityNotification("n2", "1600/1601 Bank Rule Active", "Official bank calls are protected from false blocking.", "Yesterday", false)
        )
    }

    // Quick SIM Onboarding Modal
    if (showOnboarding) {
        AlertDialog(
            onDismissRequest = { showOnboarding = false },
            title = { Text("Quick Profile Setup", fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SIM number is auto-detected where supported. Enter your name to complete setup.", fontSize = 12.sp, color = Color(0xFF475569))
                    OutlinedTextField(value = userPhone, onValueChange = { userPhone = it }, label = { Text("Phone Number (Auto or Manual)") }, placeholder = { Text("Enter your mobile number") }, singleLine = true)
                    OutlinedTextField(value = userName, onValueChange = { userName = it }, label = { Text("Full Name") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (userName.isNotBlank()) {
                        prefs.edit().putString("user_name", userName).putString("user_phone", userPhone).apply()
                        if (userJwt.isNotBlank()) {
                            scope.launch { SupabaseManager.registerUserProfile(userPhone, userName, userJwt) }
                        }
                        showOnboarding = false
                    }
                }) { Text("Save & Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showOnboarding = false }) { Text("Skip") }
            }
        )
    }

    // Contact Profile Action Sheet
    selectedContact?.let { c ->
        AlertDialog(
            onDismissRequest = { selectedContact = null },
            title = { Text(c.name, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Number: ${c.phoneNumber}")
                    Text("Origin: ${IndianNumberClassifier.getOriginTag(c.phoneNumber)}", fontSize = 12.sp, color = Color(0xFF0066FF))
                    Text("Status: ${c.status.name} • Reports: ${c.verifiedReportCount}", fontSize = 12.sp)
                    if (c.status == RiskStatus.VERIFIED_FRAUD || c.status == RiskStatus.SUSPICIOUS) {
                        Text(
                            "DANGER: POSSIBLE FRAUD CALL. Never share OTP, UPI PIN, ATM PIN, or Banking password.",
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    onClick = {
                        val updated = localBlocklist.toMutableSet().apply { add(c.phoneNumber) }
                        localBlocklist = updated
                        MasterSecurityPro.saveEncryptedBlocklist(context, updated)
                        if (userJwt.isNotBlank()) {
                            scope.launch { SupabaseManager.submitFraudReport(c.phoneNumber, "Reported by user", userJwt) }
                        }
                        Toast.makeText(context, "Blocked & Reported: ${c.phoneNumber}", Toast.LENGTH_SHORT).show()
                        selectedContact = null
                    }
                ) { Text("Block & Report") }
            },
            dismissButton = {
                TextButton(onClick = { selectedContact = null }) { Text("Close") }
            }
        )
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (subScreen != "MAIN") {
                        IconButton(onClick = { subScreen = "MAIN" }) { Icon(Icons.Default.ArrowBack, null, tint = Color(0xFF0A1F5C)) }
                    } else {
                        Box(
                            modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF0066FF))
                                .clickable { subScreen = "PROFILE" },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (userName.isNotBlank()) userName.take(2).uppercase() else "TS", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                    }
                    Column {
                        Text("True Safety", color = Color(0xFF0A1F5C), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            text = if (subState.isPremiumActive) "Premium Shield Active" else "Free Shield Active",
                            color = if (subState.isPremiumActive) Color(0xFF0066FF) else Color(0xFF16A34A),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { subScreen = "NOTIFS" }) { Icon(Icons.Default.Notifications, null, tint = Color(0xFF0A1F5C)) }
                    TextButton(onClick = {
                        val next = !settings.seniorCitizenMode
                        settings = settings.copy(seniorCitizenMode = next)
                        prefs.edit().putBoolean("senior_mode", next).apply()
                    }) {
                        Text(if (settings.seniorCitizenMode) "Standard" else "Senior", color = Color(0xFF0066FF), fontSize = 12.sp)
                    }
                }
            }
        },
        bottomBar = {
            if (!settings.seniorCitizenMode && subScreen == "MAIN") {
                Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                    if (!subState.isPremiumActive) {
                        AdMobBanner()
                    }
                    NavigationBar(containerColor = Color.White) {
                    NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Phone, null) }, label = { Text("History") })
                    NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.Message, null) }, label = { Text("Inbox") })
                    NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.Dialpad, null) }, label = { Text("Dialer") })
                    NavigationBarItem(selected = selectedTab == 3, onClick = { selectedTab = 3 }, icon = { Icon(Icons.Default.Shield, null) }, label = { Text("Protect") })
                    NavigationBarItem(selected = selectedTab == 4, onClick = { selectedTab = 4 }, icon = { Icon(Icons.Default.Menu, null) }, label = { Text("More") })
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize().background(Color.White)) {
            if (settings.seniorCitizenMode) {
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                    Button(onClick = { selectedTab = 2; settings = settings.copy(seniorCitizenMode = false) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)), modifier = Modifier.fillMaxWidth().height(80.dp)) {
                        Text("CALL KARO", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Button(onClick = { subScreen = "DIGITAL_ARREST"; settings = settings.copy(seniorCitizenMode = false) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)), modifier = Modifier.fillMaxWidth().height(80.dp)) {
                        Text("FRAUD MADAD (1930)", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Button(onClick = { context.startActivity(Intent(context, PolicyActivity::class.java)) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0A1F5C)), modifier = Modifier.fillMaxWidth().height(80.dp)) {
                        Text("POLICY DEKHO", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            } else if (subScreen != "MAIN") {
                SubScreenRouter(
                    subScreen = subScreen,
                    onNavigate = { subScreen = it },
                    activity = activity,
                    billingManager = billingManager,
                    subState = subState,
                    settings = settings,
                    onUpdateSettings = { updated ->
                        settings = updated
                        prefs.edit()
                            .putBoolean("caller_id_enabled", updated.callerIdEnabled)
                            .putBoolean("auto_fraud_protection", updated.autoFraudProtection)
                            .putBoolean("after_call_popup_enabled", updated.afterCallPopupEnabled)
                            .putBoolean("sms_protection_enabled", updated.smsProtectionEnabled)
                            .putBoolean("digital_arrest_alerts", updated.digitalArrestAlerts)
                            .putBoolean("notifs_enabled", updated.notificationsEnabled)
                            .putBoolean("family_enabled", updated.familyProtectionEnabled)
                            .apply()
                    },
                    userJwt = userJwt,
                    userId = userId,
                    userName = userName,
                    userPhone = userPhone,
                    onAuthSuccess = { jwt, uid ->
                        userJwt = jwt; userId = uid
                        prefs.edit().putString("user_jwt", jwt).putString("user_id", uid).apply()
                    },
                    onSignOut = {
                        userJwt = ""; userId = ""
                        prefs.edit().remove("user_jwt").remove("user_id").apply()
                    },
                    familyMembers = familyMembers,
                    onRefreshFamily = {
                        if (userJwt.isNotBlank()) {
                            scope.launch { familyMembers = SupabaseManager.fetchFamilyMembers(userJwt) }
                        }
                    },
                    notifications = notifications,
                    remoteAppRisk = remoteAppRisk,
                    localBlocklist = localBlocklist
                )
            } else {
                when (selectedTab) {
                    // TAB 0: HOME DASHBOARD & RECENT CALLS & SEARCH
                    0 -> Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        if (!android.provider.Settings.canDrawOverlays(context)) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF1FF)),
                                border = BorderStroke(1.dp, Color(0xFF93C5FD)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable {
                                    context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                                }
                            ) {
                                Text(
                                    "Tap here once to enable Incoming Call Popup (Display over other apps)",
                                    color = Color(0xFF0A1F5C),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (hasSecurityRisk) {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFEE2E2)), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                Text("Security Alert: Root/Tamper risk detected.", color = Color(0xFFDC2626), fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                            }
                        }
                        if (remoteAppRisk.hasRisk) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)),
                                border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable { subScreen = "DIGITAL_ARREST" }
                            ) {
                                Text(
                                    "DANGER: Remote-access app (${remoteAppRisk.detectedApps.joinToString()}) installed. Never share OTP/UPI PIN during a call!",
                                    color = Color(0xFFDC2626),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search numbers, names & more", fontSize = 13.sp) },
                            trailingIcon = {
                                IconButton(onClick = {
                                    if (search.isNotBlank()) {
                                        scope.launch {
                                            val res = SupabaseManager.lookupCallerStatus(search)
                                            val origin = IndianNumberClassifier.getOriginTag(search)
                                            liveLookupStatus = "${res.classification} (${res.reportCount} reports) • $origin"
                                        }
                                    }
                                }) { Icon(Icons.Default.Search, null) }
                            },
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        liveLookupStatus?.let {
                            Text("Lookup: $it", color = Color(0xFF0066FF), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("Dialer", Icons.Default.Dialpad, Color(0xFF0066FF)) to { selectedTab = 2 },
                                Triple("Link Guard", Icons.Default.Security, Color(0xFF0A1F5C)) to { selectedTab = 1 },
                                Triple("Shield", Icons.Default.Shield, Color(0xFF16A34A)) to { selectedTab = 3 },
                                Triple("1930 Help", Icons.Default.Warning, Color(0xFFDC2626)) to { subScreen = "DIGITAL_ARREST" }
                            ).forEach { (meta, action) ->
                                val (label, icon, tint) = meta
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC)),
                                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                    modifier = Modifier.weight(1f).clickable { action() }
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
                                        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A), maxLines = 1)
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (calls.isEmpty() && contactsLoaded) {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC)), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("No contacts loaded yet", fontWeight = FontWeight.Bold, color = Color(0xFF0A1F5C))
                                    Text("Tap below to load your own phone contacts, or search any number above.", fontSize = 12.sp, color = Color(0xFF64748B))
                                    Button(onClick = {
                                        permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS))
                                    }) { Text("Load My Phone Contacts") }
                                }
                            }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(calls.filter { it.name.contains(search, true) || it.phoneNumber.contains(search) }) { c ->
                                val isSpam = c.status == RiskStatus.VERIFIED_FRAUD || c.status == RiskStatus.SUSPICIOUS
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { selectedContact = c }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier.size(44.dp).clip(CircleShape)
                                            .background(if (isSpam) Color(0xFFDC2626) else Color(0xFFEAF1FF)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isSpam) "!" else c.name.take(1),
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isSpam) Color.White else Color(0xFF0066FF)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(c.name, fontWeight = FontWeight.Bold, color = if (isSpam) Color(0xFFDC2626) else Color(0xFF0F172A))
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(1.dp, if (isSpam) Color(0xFFFCA5A5) else Color(0xFF93C5FD)),
                                                color = Color.Transparent
                                            ) {
                                                Text(
                                                    text = if (isSpam) "Spam" else "Identified",
                                                    fontSize = 10.sp,
                                                    color = if (isSpam) Color(0xFFDC2626) else Color(0xFF0066FF),
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text("${c.lastCallTime} • ${c.city}", fontSize = 11.sp, color = Color(0xFF64748B))
                                    }
                                    IconButton(onClick = { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.phoneNumber}"))) }) {
                                        Icon(Icons.Default.Phone, null, tint = Color(0xFF64748B))
                                    }
                                }
                            }
                        }
                    }

                    // TAB 1: SMS & APK LINK PROTECTION
                    1 -> Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = linkInput,
                            onValueChange = { linkInput = it },
                            placeholder = { Text("Paste suspicious SMS or .apk link...", fontSize = 12.sp) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                val res = PhishingLinkGuard.scanMessageOrUrl(linkInput)
                                linkScanMsg = "${res.riskLevel}: ${res.reason}"
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0A1F5C)),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Scan Link / SMS (On-Device Guard)", fontSize = 12.sp) }
                        linkScanMsg?.let {
                            Text(it, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (it.startsWith("SAFE")) Color(0xFF16A34A) else Color(0xFFDC2626))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("ALL", "OTP", "SPAM").forEach { chip ->
                                FilterChip(selected = smsFilter == chip, onClick = { smsFilter = chip }, label = { Text(chip, fontSize = 11.sp) })
                            }
                        }
                        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC)), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Paste any suspicious SMS or WhatsApp link above to scan it offline for .apk and phishing traps.",
                                fontSize = 12.sp,
                                color = Color(0xFF64748B),
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }

                    // TAB 2: IPHONE-STYLE INTELLIGENT DIALER
                    2 -> Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            calls.filter { dialNumber.isEmpty() || it.phoneNumber.replace(" ", "").contains(dialNumber) }.take(2).forEach { c ->
                                Row(modifier = Modifier.fillMaxWidth().clickable { selectedContact = c }, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${c.name} (${c.phoneNumber})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                                    Text(if (c.status == RiskStatus.VERIFIED_FRAUD) "Spam" else "Identified", fontSize = 11.sp, color = if (c.status == RiskStatus.VERIFIED_FRAUD) Color(0xFFDC2626) else Color(0xFF0066FF))
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = if (dialNumber.isEmpty()) "Enter number" else dialNumber,
                                fontSize = if (dialNumber.isEmpty()) 20.sp else 32.sp,
                                fontWeight = if (dialNumber.isEmpty()) FontWeight.Medium else FontWeight.Light,
                                color = if (dialNumber.isEmpty()) Color(0xFF94A3B8) else Color(0xFF0F172A),
                                maxLines = 1
                            )
                            val iosKeys = listOf(
                                listOf("1" to "", "2" to "ABC", "3" to "DEF"),
                                listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
                                listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
                                listOf("*" to "", "0" to "+", "#" to "")
                            )
                            iosKeys.forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                    row.forEach { (d, sub) ->
                                        Box(
                                            modifier = Modifier
                                                .size(72.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFF1F5F9))
                                                .clickable { if (dialNumber.length < 15) dialNumber += d },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(d, fontSize = 26.sp, fontWeight = FontWeight.Normal, color = Color(0xFF0F172A))
                                                if (sub.isNotEmpty()) {
                                                    Text(sub, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Color(0xFF64748B))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Spacer(modifier = Modifier.size(48.dp))
                                Button(
                                    onClick = { if (dialNumber.isNotBlank()) context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialNumber"))) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF34C759)),
                                    shape = CircleShape,
                                    modifier = Modifier.size(68.dp),
                                    contentPadding = PaddingValues(0.dp)
                                ) { Icon(Icons.Default.Phone, contentDescription = "Call", tint = Color.White, modifier = Modifier.size(30.dp)) }
                                IconButton(
                                    onClick = { if (dialNumber.isNotEmpty()) dialNumber = dialNumber.dropLast(1) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    if (dialNumber.isNotEmpty()) {
                                        Icon(Icons.Default.Backspace, contentDescription = "Delete", tint = Color(0xFF64748B), modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }

                    // TAB 3: PROTECT (CALL SCREENING, AI ASSISTANT, DIGITAL ARREST HUB)
                    3 -> Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                                .background(Brush.verticalGradient(listOf(Color(0xFF137317), Color(0xFF2E9E25))))
                                .padding(18.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Shield, null, tint = Color.White, modifier = Modifier.size(34.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("Fraud & Spam Shield Active", color = Color.White, fontWeight = FontWeight.ExtraBold)
                                Text("${localBlocklist.size} blocked numbers • 1600/1601 Bank Safe", color = Color(0xFFDCFCE7), fontSize = 11.sp)
                            }
                        }

                        Button(
                            onClick = {
                                val perms = mutableListOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
                                permissionLauncher.launch(perms.toTypedArray())
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    val rm = context.getSystemService(RoleManager::class.java)
                                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && !rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                                        roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0066FF)),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Activate Call Screening & Permissions") }

                        OutlinedButton(
                            onClick = {
                                if (!android.provider.Settings.canDrawOverlays(context)) {
                                    val i = Intent(
                                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    context.startActivity(i)
                                } else {
                                    Toast.makeText(context, "Popup Overlay Permission already active!", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Enable Incoming Call Popup (Overlay)") }

                        Button(
                            onClick = { subScreen = "DIGITAL_ARREST" },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Digital Arrest & Fraud Protection Hub") }


                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Set True Safety as WhatsApp Link Guard") }

                        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC)), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("AI Busy Assistant (Written Only • No Recording)", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = Color(0xFF0A1F5C))
                                Text("Reply template: ${AiAssistantManager.SAFE_BUSY_REPLY_HI}", fontSize = 11.sp, color = Color(0xFF334155))
                            }
                        }
                    }

                    // TAB 4: MORE HUB (ALL REMAINING SCREENS)
                    4 -> Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Account & Safety Center", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                        listOf(
                            Triple("AUTH", "Login / Register (Supabase)", if (userJwt.isBlank()) "Sign in to sync reports & family" else "Signed in"),
                            Triple("PREMIUM", "True Safety Premium", if (subState.isPremiumActive) "Active" else "Upgrade via Google Play"),
                            Triple("FAMILY", "Family Protection", "Consent-based family safety alerts"),
                            Triple("DIGITAL_ARREST", "Digital Arrest & Banking Shield", "Remote-access app check & 1930"),
                            Triple("SETTINGS", "Settings", "All caller, spam, notification toggles"),
                            Triple("PRIVACY", "Privacy Dashboard", "Policy, consents & data deletion"),
                            Triple("PROFILE", "User Profile", "Manage name & SIM number"),
                            Triple("HELP", "Help & Support", "1930 Cyber Helpline & 1909 DND")
                        ).forEach { (key, title, sub) ->
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC)),
                                modifier = Modifier.fillMaxWidth().clickable { subScreen = key }
                            ) {
                                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF0A1F5C))
                                        Text(sub, fontSize = 11.sp, color = Color(0xFF64748B))
                                    }
                                    Icon(Icons.Default.ChevronRight, null, tint = Color(0xFF94A3B8))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SubScreenRouter(
    subScreen: String,
    onNavigate: (String) -> Unit,
    activity: androidx.fragment.app.FragmentActivity,
    billingManager: BillingManager,
    subState: com.truesafety.app.billing.SubscriptionState,
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    userJwt: String,
    userId: String,
    userName: String,
    userPhone: String,
    onAuthSuccess: (String, String) -> Unit,
    onSignOut: () -> Unit,
    familyMembers: List<FamilyMember>,
    onRefreshFamily: () -> Unit,
    notifications: List<SecurityNotification>,
    remoteAppRisk: RemoteAppRisk,
    localBlocklist: Set<String>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (subScreen) {
            "AUTH" -> {
                var email by remember { mutableStateOf("") }
                var pass by remember { mutableStateOf("") }
                var authMsg by remember { mutableStateOf("") }
                Text("Login / Registration", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password (min 6 chars)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch {
                            val r = SupabaseManager.signInWithEmail(email, pass)
                            authMsg = r.message
                            if (r.success) onAuthSuccess(r.accessToken, r.userId)
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Sign In") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            val r = SupabaseManager.signUpWithEmail(email, pass)
                            authMsg = r.message
                            if (r.success && r.accessToken.isNotBlank()) onAuthSuccess(r.accessToken, r.userId)
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Register") }
                }
                if (userJwt.isNotBlank()) {
                    TextButton(onClick = { onSignOut(); authMsg = "Signed out" }) { Text("Sign Out", color = Color(0xFFDC2626)) }
                }
                if (authMsg.isNotBlank()) Text(authMsg, fontSize = 12.sp, color = Color(0xFF0066FF))
            }

            "PREMIUM" -> {
                Text("True Safety Premium", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                Text(subState.statusMessage, fontSize = 12.sp, color = Color(0xFF0066FF), fontWeight = FontWeight.Bold)
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC)), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Premium Benefits (Google Play Verified):", fontWeight = FontWeight.Bold)
                        Text("• Ad-free Caller ID & Advanced Spam Protection", fontSize = 12.sp)
                        Text("• Enhanced Fraud & Family Protection Dashboard", fontSize = 12.sp)
                        Text("• Priority Support & Detailed Security Activity", fontSize = 12.sp)
                    }
                }
                Button(onClick = {
                    Toast.makeText(context, billingManager.launchSubscription(activity, BillingManager.SKU_MONTHLY), Toast.LENGTH_LONG).show()
                }, modifier = Modifier.fillMaxWidth()) { Text("Monthly Premium (Google Play)") }
                Button(onClick = {
                    Toast.makeText(context, billingManager.launchSubscription(activity, BillingManager.SKU_ANNUAL), Toast.LENGTH_LONG).show()
                }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0A1F5C)), modifier = Modifier.fillMaxWidth()) { Text("Annual Premium (Google Play)") }
                OutlinedButton(onClick = { billingManager.restorePurchases() }, modifier = Modifier.fillMaxWidth()) { Text("Restore Purchases") }
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/account/subscriptions")))
                }) { Text("Manage Subscription in Google Play") }
            }

            "DIGITAL_ARREST" -> {
                Text("Digital Arrest & Fraud Shield", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFDC2626))
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("DANGER: POSSIBLE FRAUD CALL", fontWeight = FontWeight.ExtraBold, color = Color(0xFFDC2626))
                        FraudProtectionEngine.SAFETY_CHECKLIST.forEach { line ->
                            Text("• $line", fontSize = 12.sp, color = Color(0xFF0F172A))
                        }
                    }
                }
                Text(
                    text = if (remoteAppRisk.hasRisk) "Remote-access apps found: ${remoteAppRisk.detectedApps.joinToString()}" else "No risky remote-access apps (AnyDesk/TeamViewer) detected.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (remoteAppRisk.hasRisk) Color(0xFFDC2626) else Color(0xFF16A34A)
                )
                Button(
                    onClick = { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:1930"))) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Call 1930 Cyber Crime Helpline") }
            }

            "FAMILY" -> {
                var fName by remember { mutableStateOf("") }
                var fPhone by remember { mutableStateOf("") }
                var consentChecked by remember { mutableStateOf(false) }
                Text("Family Protection (Consent-Based)", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                OutlinedTextField(value = fName, onValueChange = { fName = it }, label = { Text("Family Member Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = fPhone, onValueChange = { fPhone = it }, label = { Text("Phone Number") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = consentChecked, onCheckedChange = { consentChecked = it })
                    Text("Family member has given explicit consent for fraud alerts.", fontSize = 12.sp)
                }
                Button(onClick = {
                    if (userJwt.isBlank() || !consentChecked || fName.isBlank() || fPhone.isBlank()) {
                        Toast.makeText(context, "Sign in & confirm consent first", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch {
                            val ok = SupabaseManager.addFamilyMember(userId, fName, fPhone, true, userJwt)
                            if (ok) { onRefreshFamily(); fName = ""; fPhone = "" }
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Add Family Member") }
                familyMembers.forEach { m ->
                    Text("• ${m.name} (${m.phone}) • Consent: ${m.consentGranted}", fontSize = 12.sp)
                }
            }

            "SETTINGS" -> {
                Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                SettingToggleRow("Caller ID", settings.callerIdEnabled) { onUpdateSettings(settings.copy(callerIdEnabled = it)) }
                SettingToggleRow("Auto Fraud Protection", settings.autoFraudProtection) { onUpdateSettings(settings.copy(autoFraudProtection = it)) }
                SettingToggleRow("After-Call Popup", settings.afterCallPopupEnabled) { onUpdateSettings(settings.copy(afterCallPopupEnabled = it)) }
                SettingToggleRow("SMS Link Protection", settings.smsProtectionEnabled) { onUpdateSettings(settings.copy(smsProtectionEnabled = it)) }
                SettingToggleRow("Digital Arrest Alerts", settings.digitalArrestAlerts) { onUpdateSettings(settings.copy(digitalArrestAlerts = it)) }
                SettingToggleRow("Notifications", settings.notificationsEnabled) { onUpdateSettings(settings.copy(notificationsEnabled = it)) }
                Text("Blocked Numbers: ${localBlocklist.size}", fontSize = 12.sp, color = Color(0xFF64748B))
                Text("App Version: 2.0.0 (com.truesafety.app)", fontSize = 12.sp, color = Color(0xFF64748B))
            }

            "PRIVACY" -> {
                Text("Privacy Dashboard", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                Text("DPDP Act 2023 Compliant: No secret call recording, no hidden SMS uploads.", fontSize = 12.sp)
                Button(onClick = { context.startActivity(Intent(context, PolicyActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("View Privacy Policy & Terms (EN / HI)")
                }
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    onClick = {
                        if (userJwt.isBlank()) {
                            Toast.makeText(context, "Sign in first to delete cloud account data", Toast.LENGTH_SHORT).show()
                        } else {
                            scope.launch {
                                val ok = SupabaseManager.deleteMyUserData(userJwt)
                                Toast.makeText(context, if (ok) "Cloud data deleted" else "Deletion failed", Toast.LENGTH_SHORT).show()
                                if (ok) onSignOut()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Delete My Account & Data") }
            }

            "NOTIFS" -> {
                Text("Security Notifications", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                notifications.forEach { n ->
                    Card(colors = CardDefaults.cardColors(containerColor = if (n.isHighRisk) Color(0xFFFEF2F2) else Color(0xFFF8FAFC)), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(n.title, fontWeight = FontWeight.Bold, color = if (n.isHighRisk) Color(0xFFDC2626) else Color(0xFF0A1F5C))
                            Text(n.message, fontSize = 12.sp)
                        }
                    }
                }
            }

            "PROFILE" -> {
                Text("User Profile", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                Text("Name: ${userName.ifBlank { "Not set" }}", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Phone: ${userPhone.ifBlank { "Not set" }}", fontSize = 14.sp)
                Button(onClick = { onNavigate("AUTH") }, modifier = Modifier.fillMaxWidth()) { Text("Manage Login / Account") }
            }

            "HELP" -> {
                Text("Help & Support", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                Text("• Cyber Crime Helpline: 1930\n• TRAI DND Spam Report: 1909\n• Official Portal: cybercrime.gov.in", fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun SettingToggleRow(title: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}
