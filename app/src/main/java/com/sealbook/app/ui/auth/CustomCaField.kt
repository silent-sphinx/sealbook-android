package com.sealbook.app.ui.auth

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.ui.theme.*
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lets the user trust their server's own certificate authority, or its
 * self-signed certificate, for a server the public roots do not vouch for.
 */
@Composable
fun CustomCaField(
    ca: CustomCa?,
    onChange: (CustomCa?) -> Unit,
    enabled: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use(CustomCa::read)
                        ?: throw CustomCa.Invalid("That file could not be opened.")
                }
            }
            result
                .onSuccess { error = null; onChange(it) }
                .onFailure { error = (it as? CustomCa.Invalid)?.message ?: "That file could not be read." }
        }
    }

    Column {
        Text("Certificate authority", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "Only needed if your server uses a self-signed certificate or one from your own CA.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(modifier = Modifier.height(10.dp))
        if (ca == null) {
            OutlinedButton(
                // Pickers rarely label .pem or .crt files with a certificate type, so any file is offered.
                onClick = { pick.launch(arrayOf("*/*")) },
                enabled = enabled,
                shape = Radius.Md,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Add CA certificate")
            }
        } else {
            val expired = ca.notAfter.before(Date())
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Default.VerifiedUser,
                    contentDescription = null,
                    tint = Accent,
                    modifier = Modifier.padding(top = 2.dp).size(18.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(ca.subject, color = TextPrimary, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        ca.fingerprint,
                        color = TextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = FontSize.Caption,
                        lineHeight = 16.sp,
                    )
                    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(ca.notAfter)
                    Text(
                        if (expired) "Expired $date" else "Expires $date",
                        color = if (expired) Danger else TextMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { error = null; onChange(null) }, enabled = enabled) {
                    Text("Remove", color = TextMuted)
                }
            }
        }
        error?.let {
            Spacer(modifier = Modifier.height(6.dp))
            Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
        }
    }
}
