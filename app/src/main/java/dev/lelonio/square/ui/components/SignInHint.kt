package dev.lelonio.square.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Where the library would be thinner without an account: the home page and the
 * library. The account is the listener's LK ID, which carries the same
 * VeloMusic library the other devices already have.
 */
@Composable
fun SignInHint(onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    LkSignInBanner(onSignIn = onSignIn, modifier = modifier)
}
