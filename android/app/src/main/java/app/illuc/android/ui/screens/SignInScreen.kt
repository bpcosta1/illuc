package app.illuc.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.illuc.android.BuildConfig
import app.illuc.android.ui.components.CoastalHeroBanner
import app.illuc.android.ui.components.GlassControlSurface
import app.illuc.android.ui.components.IllucBrandMark
import app.illuc.android.ui.state.SignInUiState
import app.illuc.android.ui.theme.LocalIllucColors

@Composable
fun SignInScreen(
    state: SignInUiState,
    sessionExpiredNotice: String?,
    onServerUrlChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onDeviceNameChange: (String) -> Unit,
    onTestConnection: () -> Unit,
    onSignIn: () -> Unit,
    onDismissSessionNotice: () -> Unit,
) {
    val colors = LocalIllucColors.current
    var showPassword by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CoastalHeroBanner(
                height = 248.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    GlassControlSurface(
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.align(Alignment.TopStart),
                    ) {
                        IllucBrandMark(
                            iconSize = 30.dp,
                            textColor = colors.primaryText,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!sessionExpiredNotice.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.errorContainer,
                        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Session expired",
                                tint = colors.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = sessionExpiredNotice,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onDismissSessionNotice) {
                                Text("OK")
                            }
                        }
                    }
                }

                // Opaque form card for contrast and legibility
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.divider),
                    shadowElevation = 2.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Sign in to your travel journal",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.primaryText,
                            )
                            Text(
                                text = "Connect to your self-hosted Illuc server to sync trips for offline travel.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText,
                            )
                        }

                        OutlinedTextField(
                            value = state.serverUrl,
                            onValueChange = onServerUrlChange,
                            label = { Text("Server URL") },
                            placeholder = { Text("https://trips.example.com") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Rounded.Dns, contentDescription = null)
                            },
                            singleLine = true,
                            isError = state.urlError != null,
                            supportingText = {
                                when {
                                    state.urlError != null -> Text(state.urlError, color = colors.error)
                                    state.verifiedServerInfo != null -> Text(
                                        "Connected to ${state.verifiedServerInfo.name} ${state.verifiedServerInfo.version}",
                                        color = colors.action,
                                    )
                                    BuildConfig.DEBUG -> Text(
                                        "Use https:// (debug builds also allow http://10.0.2.2 or localhost)",
                                    )
                                    else -> Text("Use your server's https:// address")
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        // Connection status feedback kept separate from wrong password errors
                        if (state.connectionError != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = colors.errorContainer,
                                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.35f)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudOff,
                                        contentDescription = "Connection error",
                                        tint = colors.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "Connection error",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.error,
                                        )
                                        Text(
                                            text = state.connectionError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.primaryText,
                                        )
                                    }
                                }
                            }
                        } else if (state.verifiedServerInfo != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = colors.selected,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Server reachable",
                                        tint = colors.action,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "${state.verifiedServerInfo.name} v${state.verifiedServerInfo.version} is reachable",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.primaryText,
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = state.password,
                            onValueChange = onPasswordChange,
                            label = { Text("Instance password") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Rounded.Lock, contentDescription = null)
                            },
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) {
                                            Icons.Rounded.VisibilityOff
                                        } else {
                                            Icons.Rounded.Visibility
                                        },
                                        contentDescription = if (showPassword) "Hide password" else "Show password",
                                    )
                                }
                            },
                            visualTransformation = if (showPassword) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            singleLine = true,
                            isError = state.authError != null,
                            supportingText = state.authError?.let { msg ->
                                { Text(msg, color = colors.error) }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!state.isSigningIn) onSignIn()
                                },
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = state.deviceName,
                            onValueChange = onDeviceNameChange,
                            label = { Text("Device name (optional)") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Rounded.Smartphone, contentDescription = null)
                            },
                            singleLine = true,
                            supportingText = { Text("Shown in active sessions on this Illuc instance") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onTestConnection,
                                enabled = !state.isTestingConnection && !state.isSigningIn && state.serverUrl.isNotBlank(),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 52.dp),
                            ) {
                                if (state.isTestingConnection) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text("Test server")
                                }
                            }

                            Button(
                                onClick = onSignIn,
                                enabled = !state.isSigningIn && state.serverUrl.isNotBlank() && state.password.isNotEmpty(),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .defaultMinSize(minHeight = 52.dp),
                            ) {
                                if (state.isSigningIn) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.onAction,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Signing in")
                                } else {
                                    Text("Sign in")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
