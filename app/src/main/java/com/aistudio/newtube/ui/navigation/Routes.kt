package com.aistudio.newtube.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object HomeRoute

@Serializable
object SearchRoute

@Serializable
object DownloadsRoute

@Serializable
object AccountRoute

@Serializable
object SubscriptionsRoute

@Serializable
object LibraryRoute

@Serializable
data class ChannelRoute(
    val channelUrl: String,
    val channelName: String = ""
)

@Serializable
data class PlaylistRoute(
    val localPlaylistId: Long = -1L,
    val remotePlaylistUrl: String = "",
    val title: String = "Playlist"
)

@Serializable
object SettingsRoute
