package com.truesafety.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.truesafety.app.MainActivity
import com.truesafety.app.R
import com.truesafety.app.security.MasterSecurityPro
import kotlinx.coroutines.delay

class SplashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LaunchedEffect(Unit) {
                delay(800)
                val accepted = MasterSecurityPro.getEncryptedPrefs(this@SplashActivity)
                    .getBoolean("policy_accepted", false)
                val next = if (accepted) MainActivity::class.java else PolicyActivity::class.java
                startActivity(Intent(this@SplashActivity, next))
                finish()
            }
            Column(
                modifier = Modifier.fillMaxSize().background(Color.White),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ts_logo),
                    contentDescription = "True Safety Logo",
                    modifier = Modifier.size(96.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text("True Safety", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A1F5C))
                Text("Caller ID & Digital Fraud Shield", fontSize = 12.sp, color = Color(0xFF64748B))
            }
        }
    }
}
