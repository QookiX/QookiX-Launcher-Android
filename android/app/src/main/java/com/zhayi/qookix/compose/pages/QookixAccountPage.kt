package com.zhayi.qookix.compose.pages

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.zhayi.qookix.compose.ui.QkDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class QookixAuthMode { Login, Register, TwoFa, Forgot, VerifySent, ForgotSent }

@Composable
internal fun QookixSignInCard(account: QookixAccount, modifier: Modifier = Modifier) {
    var loginOpen by remember { mutableStateOf(false) }
    com.zhayi.qookix.compose.ui.QkCard(modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(QkSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.qookix_account_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.qookix_account_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(R.string.qookix_account_login),
                onClick = { loginOpen = true },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                compact = true,
            )
        }
    }
    if (loginOpen) QookixLoginDialog(account) { loginOpen = false }
}

@Composable
internal fun QookixLoginDialog(account: QookixAccount, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(QookixAuthMode.Login) }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var challenge by remember { mutableStateOf<String?>(null) }

    var rUsername by remember { mutableStateOf("") }
    var rEmail by remember { mutableStateOf("") }
    var rPassword by remember { mutableStateOf("") }
    var rNickname by remember { mutableStateOf("") }
    var rInvite by remember { mutableStateOf("") }
    var agreedTerms by remember { mutableStateOf(false) }
    var policy by remember { mutableStateOf<QookixRegisterPolicy?>(null) }

    var forgotLogin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorCode by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(mode) {
        if (mode == QookixAuthMode.Register && policy == null) {
            policy = runCatching { account.registerPolicy() }.getOrNull()
        }
    }

    fun openUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    val canSubmit = !busy && when (mode) {
        QookixAuthMode.Login -> login.isNotBlank() && password.isNotEmpty()
        QookixAuthMode.TwoFa -> code.isNotBlank()
        QookixAuthMode.Register -> policy?.turnstileRequired != true &&
            rUsername.isNotBlank() && rEmail.isNotBlank() && rPassword.length >= 8 && agreedTerms &&
            (policy?.inviteRequired != true || rInvite.isNotBlank())
        QookixAuthMode.Forgot -> forgotLogin.isNotBlank()
        QookixAuthMode.VerifySent, QookixAuthMode.ForgotSent -> true
    }

    fun submit() {
        if (!canSubmit) return
        focusManager.clearFocus()
        if (mode == QookixAuthMode.VerifySent || mode == QookixAuthMode.ForgotSent) {
            mode = QookixAuthMode.Login
            error = null
            info = null
            return
        }
        busy = true
        error = null
        errorCode = ""
        info = null
        scope.launch {
            try {
                when (mode) {
                    QookixAuthMode.Login -> {
                        val c = account.login(login, password)
                        password = ""
                        if (c == null) onDismiss() else {
                            challenge = c
                            mode = QookixAuthMode.TwoFa
                        }
                    }
                    QookixAuthMode.TwoFa -> {
                        account.verify(challenge.orEmpty(), code)
                        challenge = null
                        onDismiss()
                    }
                    QookixAuthMode.Register -> {
                        val reply = account.register(rUsername, rEmail, rPassword, rNickname, rInvite, agreedTerms)
                        rPassword = ""
                        if (reply.emailVerificationRequired) {
                            login = rUsername.trim()
                            mode = QookixAuthMode.VerifySent
                        } else {
                            onDismiss()
                        }
                    }
                    QookixAuthMode.Forgot -> {
                        account.forgotPassword(forgotLogin)
                        mode = QookixAuthMode.ForgotSent
                    }
                    else -> Unit
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                errorCode = (failed as? QookixServiceError)?.code.orEmpty()
                error = qookixErrorText(context, failed)
            } finally {
                busy = false
            }
        }
    }

    QkDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Text(
                stringResource(
                    when (mode) {
                        QookixAuthMode.Register -> R.string.qookix_register_title
                        QookixAuthMode.TwoFa -> R.string.qookix_2fa_title
                        QookixAuthMode.Forgot, QookixAuthMode.ForgotSent -> R.string.qookix_forgot_title
                        else -> R.string.qookix_account_title
                    },
                ),
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(QkSpacing.sm),
            ) {
                when (mode) {
                    QookixAuthMode.Login -> {
                        OutlinedTextField(
                            value = login,
                            onValueChange = { login = it },
                            label = { Text(stringResource(R.string.qookix_account_username)) },
                            enabled = !busy,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.qookix_account_password)) },
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.qookix_register_action),
                                onClick = {
                                    mode = QookixAuthMode.Register
                                    agreedTerms = false
                                    error = null
                                    errorCode = ""
                                },
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                                enabled = !busy,
                                compact = true,
                            )
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.qookix_forgot_action),
                                onClick = {
                                    mode = QookixAuthMode.Forgot
                                    forgotLogin = login
                                    error = null
                                    errorCode = ""
                                },
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                                enabled = !busy,
                                compact = true,
                            )
                        }
                        if (errorCode == "email_not_verified" || errorCode == "email_unverified") {
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.qookix_resend_verify),
                                onClick = {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        try {
                                            account.resendVerification(login)
                                            info = context.getString(R.string.qookix_resend_verify_sent)
                                        } catch (e: Exception) {
                                            error = qookixErrorText(context, e)
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Outlined,
                                enabled = !busy && login.isNotBlank(),
                                compact = true,
                            )
                        }
                    }

                    QookixAuthMode.TwoFa -> {
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text(stringResource(R.string.qookix_2fa_code)) },
                            enabled = !busy,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    QookixAuthMode.Register -> {
                        if (policy?.turnstileRequired == true) {
                            Text(stringResource(R.string.qookix_register_turnstile_hint))
                            com.zhayi.qookix.compose.ui.QkButton(
                                text = stringResource(R.string.qookix_register_open_web),
                                onClick = { openUrl("https://service.qookix.cn/register.html") },
                                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                                compact = true,
                            )
                        } else {
                            OutlinedTextField(
                                value = rUsername,
                                onValueChange = { rUsername = it },
                                label = { Text(stringResource(R.string.qookix_account_username)) },
                                enabled = !busy,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = rEmail,
                                onValueChange = { rEmail = it },
                                label = { Text(stringResource(R.string.qookix_register_email)) },
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = rPassword,
                                onValueChange = { rPassword = it },
                                label = { Text(stringResource(R.string.qookix_account_password)) },
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = rNickname,
                                onValueChange = { rNickname = it },
                                label = { Text(stringResource(R.string.qookix_register_nickname_opt)) },
                                enabled = !busy,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (policy?.inviteRequired == true) {
                                OutlinedTextField(
                                    value = rInvite,
                                    onValueChange = { rInvite = it },
                                    label = { Text(stringResource(R.string.qookix_register_invite_code)) },
                                    enabled = !busy,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = agreedTerms, onCheckedChange = { agreedTerms = it }, enabled = !busy)
                                Text(
                                    stringResource(R.string.qookix_register_agree_terms),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                com.zhayi.qookix.compose.ui.QkButton(
                                    text = stringResource(R.string.qookix_register_view_terms),
                                    onClick = {
                                        openUrl(policy?.termsUrl ?: "https://docs.qookix.cn/agreement.html")
                                    },
                                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                                    compact = true,
                                )
                            }
                        }
                    }

                    QookixAuthMode.Forgot -> {
                        Text(stringResource(R.string.qookix_forgot_hint), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = forgotLogin,
                            onValueChange = { forgotLogin = it },
                            label = { Text(stringResource(R.string.qookix_account_username)) },
                            enabled = !busy,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    QookixAuthMode.VerifySent -> Text(stringResource(R.string.qookix_verify_sent))
                    QookixAuthMode.ForgotSent -> Text(stringResource(R.string.qookix_forgot_sent))
                }
                info?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (mode == QookixAuthMode.Register && policy?.turnstileRequired == true) {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(R.string.qookix_back_to_login),
                    onClick = { mode = QookixAuthMode.Login },
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                    compact = true,
                )
            } else {
                com.zhayi.qookix.compose.ui.QkButton(
                    text = stringResource(
                        when (mode) {
                            QookixAuthMode.Register ->
                                if (busy) R.string.qookix_register_submitting else R.string.qookix_register_submit
                            QookixAuthMode.Forgot -> R.string.qookix_forgot_send
                            QookixAuthMode.VerifySent, QookixAuthMode.ForgotSent -> R.string.qookix_back_to_login
                            else -> if (busy) R.string.qookix_account_signing_in else R.string.qookix_account_login
                        },
                    ),
                    onClick = ::submit,
                    tone = com.zhayi.qookix.compose.ui.QkButtonTone.Filled,
                    enabled = canSubmit,
                    compact = true,
                )
            }
        },
        dismissButton = {
            com.zhayi.qookix.compose.ui.QkButton(
                text = stringResource(if (mode == QookixAuthMode.Login) R.string.dialog_cancel else R.string.qookix_back_to_login),
                onClick = {
                    if (mode == QookixAuthMode.Login) {
                        onDismiss()
                    } else {
                        mode = QookixAuthMode.Login
                        challenge = null
                        code = ""
                        error = null
                        errorCode = ""
                        info = null
                    }
                },
                tone = com.zhayi.qookix.compose.ui.QkButtonTone.Text,
                enabled = !busy,
                compact = true,
            )
        },
    )
}
