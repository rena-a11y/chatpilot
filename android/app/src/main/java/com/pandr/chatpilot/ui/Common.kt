package com.pandr.chatpilot.ui

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.pandr.chatpilot.ChatPilotApp
import com.pandr.chatpilot.data.Repository
import java.text.DateFormat
import java.util.Date

@Composable
fun rememberRepository(): Repository = (LocalContext.current.applicationContext as ChatPilotApp).repository

fun relativeTime(millis: Long): String =
    DateUtils.getRelativeTimeSpanString(millis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

fun clockTime(millis: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))
