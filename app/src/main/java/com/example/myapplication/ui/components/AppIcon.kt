package com.example.myapplication.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.example.myapplication.R

enum class AppIcon(@param:DrawableRes val resId: Int) {
    Link(R.drawable.ic_link),
    Paste(R.drawable.ic_paste),
    ArrowForward(R.drawable.ic_arrow_forward),
    ArrowBack(R.drawable.ic_arrow_back),
    Download(R.drawable.ic_download),
    Home(R.drawable.ic_home),
    Refresh(R.drawable.ic_refresh),
    Close(R.drawable.ic_close),
    Image(R.drawable.ic_image),
    Video(R.drawable.ic_video),
    Play(R.drawable.ic_play),
    Check(R.drawable.ic_check),
    CheckCircle(R.drawable.ic_check_circle),
    Error(R.drawable.ic_error),
    Warning(R.drawable.ic_warning),
    OpenExternal(R.drawable.ic_open_external),
    ChevronDown(R.drawable.ic_chevron_down),
    ChevronUp(R.drawable.ic_chevron_up),
    Globe(R.drawable.ic_globe),
    Copy(R.drawable.ic_copy),
    AutoRenew(R.drawable.ic_autorenew),
    Search(R.drawable.ic_search),
    Instagram(R.drawable.ic_instagram),
    Facebook(R.drawable.ic_facebook),
    YouTube(R.drawable.ic_youtube),
    Pinterest(R.drawable.ic_pinterest),
    TikTok(R.drawable.ic_tiktok),
    X(R.drawable.ic_x),
    Reddit(R.drawable.ic_reddit),
    Lock(R.drawable.ic_lock),
    LockOpen(R.drawable.ic_lock_open),
    Fingerprint(R.drawable.ic_fingerprint),
    Account(R.drawable.ic_account),
    Google(R.drawable.ic_google)
}

@Composable
fun AppIconView(
    icon: AppIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    Icon(
        painter = painterResource(icon.resId),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}
