package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Virtual Business Card — LinkedIn-style hero strip (banner photo + round profile picture overlapping the banner edge), then the
 * profile text (Name / Titles / Company / Location / Website), then a QR code that encodes the website URL; tapping the QR opens the
 * [QrGallery] over it. Without a banner or a picture it falls back to a solid brand colour and an initials avatar.
 */
@Composable
fun BusinessCard(env: WalletEnv, profile: WalletProfile, colors: WalletColors, onClose: () -> Unit, openGallery: Boolean = false) {
    val haptic = LocalHapticFeedback.current
    var gallery by remember { mutableStateOf(openGallery) }
    val banner by produceState<ImageBitmap?>(null, profile.bannerPath) { value = env.localImage(profile.bannerPath) }
    val picture by produceState<ImageBitmap?>(null, profile.picturePath) { value = env.localImage(profile.picturePath) }

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // ── Hero strip: banner photo + overlapping circular avatar ──
            Box(Modifier.fillMaxWidth().height(200.dp)) {
                val top = banner
                if (top != null) {
                    Image(top, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(140.dp))
                } else {
                    Box(Modifier.fillMaxWidth().height(140.dp).background(colors.card))
                }
                Box(
                    Modifier.align(Alignment.BottomStart).padding(start = 18.dp).size(110.dp)
                        .border(3.dp, Color.White, CircleShape).padding(3.dp).clip(CircleShape).background(colors.avatar),
                    contentAlignment = Alignment.Center,
                ) {
                    val face = picture
                    if (face != null) {
                        Image(face, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Text(profile.initials.ifBlank { "•" }, color = Color.White, fontWeight = FontWeight.Bold,
                            fontSize = with(LocalDensity.current) { (110.dp * 0.42f).toSp() })
                    }
                }
            }

            // ── Identity block ─────────────────────────────────────────
            Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                Text(profile.name, color = colors.text, fontSize = 24.sp, modifier = Modifier.padding(top = 2.dp))
                Text(profile.titles, color = colors.text, fontSize = 14.sp, modifier = Modifier.alpha(0.85f).padding(top = 4.dp))
                Spacer(Modifier.height(6.dp))
                Text(profile.company, color = colors.text, fontSize = 16.sp, modifier = Modifier.padding(top = 2.dp))
                Text(profile.location, color = colors.text, fontSize = 14.sp, modifier = Modifier.alpha(0.75f).padding(top = 2.dp))
                Text(profile.website, color = colors.text, fontSize = 14.sp,
                    modifier = Modifier.alpha(0.85f).padding(top = 4.dp).clickable { env.openUrl(profile.websiteUrl) })
            }

            Spacer(Modifier.height(16.dp))

            // ── QR code linking to the website ─────────────────────────
            Column(
                Modifier.fillMaxWidth().padding(start = 18.dp, top = 12.dp, end = 18.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val sweep = Brush.sweepGradient(listOf(colors.frameStart, colors.avatar, colors.frameStart))
                Box(
                    Modifier.padding(top = 6.dp).size(70.dp)
                        .clip(RoundedCornerShape(24.dp)).background(sweep)
                        .padding(6.dp).clip(RoundedCornerShape(18.dp)).background(Color.White)
                        .padding(4.dp)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            gallery = true
                        },
                ) {
                    env.QrImage(profile.websiteUrl, "Website QR", Modifier.fillMaxSize(), QrInk.Rainbow)
                }
                if (!env.hasSystemBack) {
                    Text("Close", color = colors.text, modifier = Modifier.alpha(0.7f).clickable { onClose() }.padding(top = 24.dp))
                }
            }
        }
        if (gallery) QrGallery(env, colors, onClose = { gallery = false })
    }
}
