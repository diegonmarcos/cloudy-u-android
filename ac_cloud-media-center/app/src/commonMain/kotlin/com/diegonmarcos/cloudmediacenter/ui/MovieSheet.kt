package com.diegonmarcos.cloudmediacenter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.diegonmarcos.cloudmediacenter.pages.MovieDetail

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovieSheet(movie: MovieDetail, open: (String) -> Unit, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (movie.poster != null) AsyncImage(movie.poster, movie.title, Modifier.width(110.dp).aspectRatio(2f / 3f))
                Column {
                    Text(movie.title, style = MaterialTheme.typography.titleLarge)
                    listOf(movie.facts, movie.genre, movie.director).filter { it.isNotEmpty() }.forEach { Text(it, color = dim()) }
                }
            }
            Text(movie.plot)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { open(movie.imdbUrl) }) { Text("IMDb ↗") }
                Button(onClick = { open(movie.trailerUrl) }) { Text("Trailer ↗") }
            }
        }
    }
}
