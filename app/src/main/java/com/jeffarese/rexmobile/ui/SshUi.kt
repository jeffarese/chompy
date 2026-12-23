package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.rex.ssh.KnownServers
import com.jeffarese.rexmobile.rex.ssh.SshKey
import com.jeffarese.rexmobile.rex.ssh.SshTarget
import com.jeffarese.rexmobile.rex.ssh.SshTunnels
import com.jeffarese.rexmobile.ui.onboarding.Problem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** This phone's SSH key, and the command that lets it in, to run on the computer. */
@Composable
internal fun SshKeyCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Making it the first time takes a moment.
    val key by produceState<Result<SshKey>?>(null) { value = withContext(Dispatchers.IO) { runCatching { SshKey.ofThisPhone() } } }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Rex.surfaceHigh).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("This phone's SSH key", color = Rex.text, fontWeight = FontWeight.Medium)
        val made = key?.getOrNull()
        when {
            key == null -> Text("Making a key…", color = Rex.textDim, fontSize = 13.sp)
            made == null -> Text("Couldn't make a key: ${key?.exceptionOrNull()?.message}", color = Rex.error, fontSize = 13.sp)
            else -> {
                Text(
                    "Let it in once: run this command on the computer, in Terminal. The private half never leaves this phone.",
                    color = Rex.textDim, fontSize = 13.sp, lineHeight = 18.sp,
                )
                SelectionContainer {
                    Text(made.authorizedKey, color = Rex.textFaint, fontFamily = Rex.mono, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CardAction("Copy command") { copy(context, made.installCommand) }
                    CardAction("Send command") {
                        val send = Intent(Intent.ACTION_SEND).setType(ClipDescription.MIMETYPE_TEXT_PLAIN).putExtra(Intent.EXTRA_TEXT, made.installCommand)
                        runCatching { context.startActivity(Intent.createChooser(send, "Send command")) }
                    }
                }
            }
        }
    }
}

private fun copy(context: Context, command: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("command", command))
    // Later versions show what was copied themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied command", Toast.LENGTH_SHORT).show()
}

@Composable
private fun CardAction(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(36.dp)) { Text(text, color = Rex.accent) }
}

/**
 * What the person can do here about an SSH [problem] with [url]: check the server's key, or let this phone's
 * in. Nothing for any other. [onFixed] tries again.
 */
@Composable
internal fun SshFix(problem: Problem, url: String, onFixed: () -> Unit) {
    var open by remember(problem, url) { mutableStateOf(false) }
    val label = when (problem) {
        Problem.SSH_UNKNOWN_SERVER, Problem.SSH_SERVER_CHANGED -> "Check the key"
        Problem.SSH_REFUSED -> "Show this phone's key"
        else -> return
    }
    CardAction(label) { open = true }
    if (!open) return
    if (problem == Problem.SSH_REFUSED) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Let this phone in") },
            text = { SshKeyCard() },
            confirmButton = { TextButton(onClick = { open = false; onFixed() }) { Text("Try again") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        )
    } else {
        ServerKeyDialog(SshTunnels.app.servers, SshTarget.parse(url), onClose = { open = false }, onTrusted = onFixed)
    }
}

/** Compare a server's key with what the server itself says it is, and trust it. */
@Composable
internal fun ServerKeyDialog(servers: KnownServers, target: SshTarget, onClose: () -> Unit, onTrusted: () -> Unit) {
    // As they were when it opened, so the key trusted is the one on screen, whatever connects meanwhile.
    val shown = remember { servers.offered(target) }
    val before = remember { servers.trusted(target) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (before == null) "Is this ${target.host}?" else "${target.host}'s key has changed") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shown == null) {
                    Text("Its key hasn't been read yet. Try connecting again.")
                    return@Column
                }
                if (before != null) {
                    Text("Go on only if you know why, such as the computer having been set up again. Otherwise something may be answering in its place.", color = Rex.error)
                }
                Text("It shows this key (${shown.type}):")
                Fingerprint(shown.fingerprint)
                if (before != null) {
                    Text("You trusted this one:")
                    Fingerprint(before.fingerprint)
                }
                Text("To compare, run this on the computer:")
                Text(fingerprintCommand(shown.type), fontFamily = Rex.mono, fontSize = 12.sp, lineHeight = 16.sp)
            }
        },
        confirmButton = {
            if (shown != null) TextButton(onClick = { servers.trust(target, shown); onClose(); onTrusted() }) {
                Text(if (before == null) "Trust" else "Trust the new key", color = if (before == null) Rex.accent else Rex.error)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun Fingerprint(text: String) = SelectionContainer {
    Text(text, fontFamily = Rex.mono, fontSize = 13.sp, lineHeight = 18.sp, color = Rex.text)
}

/** Prints the fingerprint of the server's own key of [type], from where sshd keeps it. */
internal fun fingerprintCommand(type: String): String {
    val name = when {
        type == "ssh-ed25519" -> "ed25519"
        type.startsWith("ecdsa-") -> "ecdsa"
        else -> "rsa"
    }
    return "ssh-keygen -lf /etc/ssh/ssh_host_${name}_key.pub"
}
