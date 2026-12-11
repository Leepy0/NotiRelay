package io.github.leepy0.notirelay.ui.components

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.leepy0.notirelay.drive.DriveAuth
import io.github.leepy0.notirelay.drive.Uploader
import kotlinx.coroutines.launch

/** Google Drive 연결 버튼이 쓰는 상태 */
class DriveConnect(
    /** 연결을 진행하는 중 (버튼을 잠근다) */
    val busy: Boolean,
    /** 마지막 시도의 실패 이유. 없으면 null */
    val error: String?,
    /** 연결 시작: 필요하면 Google 계정 선택과 허용 화면이 뜬다 */
    val start: () -> Unit,
)

/**
 * Google Drive 연결 흐름. 처음에는 Google의 계정 선택·허용 화면을 띄우고,
 * 허용이 끝나면 다시 확인한 뒤 밀린 기록을 올린다
 */
@Composable
fun rememberDriveConnect(): DriveConnect {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            busy = false
            error = "Google 계정 허용을 마치지 않았습니다. 다시 시도해 주세요."
        } else {
            scope.launch {
                when (val step = DriveAuth.connect(ctx)) {
                    DriveAuth.Step.Linked -> {
                        error = null
                        Uploader.runInApp(ctx)
                    }
                    is DriveAuth.Step.NeedsConsent -> error = "Google 계정 허용이 끝나지 않았습니다. 다시 시도해 주세요."
                    is DriveAuth.Step.Failed -> error = step.message
                }
                busy = false
            }
        }
    }

    return DriveConnect(
        busy = busy,
        error = error,
        start = {
            busy = true
            error = null
            scope.launch {
                when (val step = DriveAuth.connect(ctx)) {
                    DriveAuth.Step.Linked -> {
                        busy = false
                        Uploader.runInApp(ctx)
                    }
                    is DriveAuth.Step.NeedsConsent -> runCatching {
                        consent.launch(IntentSenderRequest.Builder(step.sender).build())
                    }.onFailure {
                        busy = false
                        error = "Google 허용 화면을 열지 못했습니다. 다시 시도해 주세요."
                    }
                    is DriveAuth.Step.Failed -> {
                        busy = false
                        error = step.message
                    }
                }
            }
        },
    )
}
