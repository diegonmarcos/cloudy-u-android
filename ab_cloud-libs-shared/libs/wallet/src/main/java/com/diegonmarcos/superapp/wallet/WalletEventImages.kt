package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The kinds that have their own plain front and back image; every other kind uses `generic`. */
val plainKinds = setOf("flight", "train", "music", "theater", "transit", "gym", "hotel", "hostel", "apartment", "vcard", "document")

fun plainImageName(kind: String, back: Boolean): String =
    "plain_${kind.takeIf { it in plainKinds } ?: "generic"}_${if (back) "back" else "front"}"

@Composable
internal fun PlainImage(kind: String, back: Boolean, modifier: Modifier = Modifier) {
    AssetImage(plainImageName(kind, back), modifier)
}

/** #2489 an event's plain front and back (ticket, pass, stay) above its details. */
@Composable
internal fun EventImages(card: WalletStore.Card) {
    listOf(false, true).forEach { back ->
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(150.dp).clip(RoundedCornerShape(16.dp))) {
            PlainImage(card.kind, back, Modifier.fillMaxWidth().height(150.dp))
            Text(
                if (back) card.barcode.ifBlank { card.number } else card.brand,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
            )
        }
    }
}
