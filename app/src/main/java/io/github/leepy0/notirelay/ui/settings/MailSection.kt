package io.github.leepy0.notirelay.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.mail.MailAccounts
import io.github.leepy0.notirelay.mail.MailClient
import io.github.leepy0.notirelay.mail.MailException
import io.github.leepy0.notirelay.mail.MailLogin
import io.github.leepy0.notirelay.mail.MailProvider
import io.github.leepy0.notirelay.mail.MailSync
import io.github.leepy0.notirelay.ui.ago
import io.github.leepy0.notirelay.ui.components.RowDivider
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.SectionHeader
import io.github.leepy0.notirelay.ui.components.StatusRow
import io.github.leepy0.notirelay.ui.components.UiState
import io.github.leepy0.notirelay.ui.components.dbState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 메일 품목 읽기: 쿠팡은 Gmail, SSG와 네이버페이는 네이버 메일로 주문 메일이 온다.
 * 앱 비밀번호는 이 화면에서 직접 넣고, 폰 안에 암호화해서만 둔다
 */
@Composable
fun MailSection() {
    val ctx = LocalContext.current.applicationContext
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()
    val running by MailSync.running.collectAsStateWithLifecycle()
    // 계정을 저장하거나 지우면 올려서 아래 줄을 다시 읽는다
    var version by remember { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val users = remember(version) { MailProvider.entries.associateWith { MailAccounts.user(ctx, it) } }
    val counts = dbState { db: Db -> db.mailCounts() }
    val anyLinked = users.values.any { it != null }

    SectionHeader("메일 품목 읽기", sub = "주문 메일에서 상품명과 수량을 읽어 기록에 덧붙입니다. 메일함은 읽기만 하고, 받는 분 이름·연락처·주소는 저장하지 않습니다.")
    SectionCard {
        MailProvider.entries.forEachIndexed { i, p ->
            if (i > 0) RowDivider()
            val user = users[p]
            StatusRow(
                icon = R.drawable.ic_mail,
                title = p.label,
                value = if (user != null) "연결됨 · $user" else "연결 안 함",
                ok = if (user != null) true else null,
                trailing = { TextButton(onClick = { editing = p.name }) { Text(if (user != null) "변경" else "연결") } },
            )
        }
        if (anyLinked) {
            RowDivider()
            if (running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        when {
                            running -> "메일을 확인하는 중입니다"
                            prefs.mailCheckedAt > 0 -> "마지막 확인 ${ago(prefs.mailCheckedAt)} · 한 시간마다 확인합니다"
                            else -> "아직 확인하지 않았습니다"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val c = (counts as? UiState.Content)?.data
                    if (c != null && c.first > 0) {
                        Text(
                            if (c.second > 0) "읽은 주문 메일 ${c.first}통 · 형식이 달라 품목을 읽지 못한 메일 ${c.second}통"
                            else "읽은 주문 메일 ${c.first}통",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (c.second > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (prefs.mailError.isNotEmpty() && !running) {
                        Text(prefs.mailError, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = { MailSync.runInApp(ctx) }, enabled = !running) { Text("지금 확인") }
            }
        }
    }

    val target = editing?.let(MailProvider::valueOf)
    if (target != null) {
        MailLoginDialog(
            provider = target,
            savedUser = users[target],
            onDone = { changed ->
                editing = null
                if (changed) {
                    version++
                    MailSync.runInApp(ctx)
                }
            },
        )
    }
}

/** 메일함 연결: 아이디와 앱 비밀번호를 넣으면 로그인을 확인한 뒤 저장한다 */
@Composable
private fun MailLoginDialog(provider: MailProvider, savedUser: String?, onDone: (changed: Boolean) -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var user by rememberSaveable { mutableStateOf(savedUser.orEmpty()) }
    // 비밀번호는 화면을 돌려도 남기지 않는다 (저장 상태에 넣지 않음)
    var password by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!checking) onDone(false) },
        title = { Text("${provider.label} 연결") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(provider.help, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text(provider.userLabel) },
                    singleLine = true,
                    enabled = !checking,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("앱 비밀번호") },
                    supportingText = { Text("계정 비밀번호가 아닙니다. 폰 안에 암호화해서만 보관합니다.") },
                    singleLine = true,
                    enabled = !checking,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                val message = error
                if (message != null) {
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                if (savedUser != null) {
                    // 지우는 동작은 저장 버튼과 떨어뜨려 둔다. 지워도 이미 읽은 기록은 남는다
                    TextButton(
                        onClick = {
                            MailAccounts.remove(ctx, provider)
                            onDone(true)
                        },
                        enabled = !checking,
                    ) { Text("${provider.label} 연결 해제", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !checking && user.isNotBlank() && password.isNotBlank(),
                onClick = {
                    checking = true
                    error = null
                    // 앱 비밀번호는 보기 좋게 띄어 쓴 채로 붙여 넣는 경우가 많아 공백을 뺀다
                    val login = MailLogin(user.trim(), password.filterNot { it.isWhitespace() })
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) {
                            try {
                                MailClient.check(provider, login)
                                if (MailAccounts.save(ctx, provider, login)) null else "폰에 저장하지 못했습니다. 다시 시도해 주세요."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: MailException) {
                                // 이유와 해결법을 담은 문구
                                e.message
                            } catch (e: Exception) {
                                // 예외 원문은 보여 주지 않는다
                                "${provider.label}에 연결하지 못했습니다 (${e.javaClass.simpleName}). 네트워크를 확인하고 다시 시도해 주세요."
                            }
                        }
                        checking = false
                        if (failure == null) onDone(true) else error = failure
                    }
                },
            ) { Text("확인하고 저장") }
        },
        dismissButton = { TextButton(onClick = { onDone(false) }, enabled = !checking) { Text("취소") } },
    )
}
