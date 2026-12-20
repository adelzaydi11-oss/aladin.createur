package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.auth.signOut
import com.example.data.LuminaAiService
import com.example.data.LuminaRepository
import com.example.data.UiState
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore

enum class LuminaTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    CHAT(
        labelRes = R.string.nav_chat,
        selectedIcon = Icons.Rounded.ChatBubble,
        unselectedIcon = Icons.Outlined.ChatBubbleOutline,
        testTag = "nav_tab_chat"
    ),
    STUDIO(
        labelRes = R.string.nav_studio,
        selectedIcon = Icons.Rounded.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_tab_studio"
    ),
    LIBRARY(
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Rounded.Devices,
        unselectedIcon = Icons.Outlined.Devices,
        testTag = "nav_tab_library"
    )
}

@Composable
fun LuminaApp(user: FirebaseUser) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = user.uid

    val repository = remember(uid) {
        val dbId = context.applicationContext.getString(R.string.firestore_database_id)
        LuminaRepository(FirebaseFirestore.getInstance(dbId))
    }
    val aiService = remember { LuminaAiService() }
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val chatViewModel: ChatViewModel = viewModel(
        key = "chat_$uid",
        factory = ChatViewModel.provideFactory(repository, aiService, uid)
    )
    val studioViewModel: StudioViewModel = viewModel(
        key = "studio_$uid",
        factory = StudioViewModel.provideFactory(repository, aiService, uid)
    )

    LaunchedEffect(uid) {
        repository.upsertUserProfile(
            userId = uid,
            displayName = user.displayName ?: "Lumina Creator",
            email = user.email,
            photoUrl = user.photoUrl?.toString()
        )
    }

    var currentTab by rememberSaveable { mutableStateOf(LuminaTab.CHAT) }
    val conversationsState by chatViewModel.conversationsState.collectAsStateWithLifecycle()
    val photosState by studioViewModel.photosState.collectAsStateWithLifecycle()
    val conversationCount = (conversationsState as? UiState.Success)?.data?.size ?: 0
    val photoCount = (photosState as? UiState.Success)?.data?.size ?: 0

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        if (useNavRail) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        header = {
                            LuminaBrandMark(
                                size = 40.dp,
                                modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
                            )
                        },
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.weight(0.15f))
                        LuminaTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (currentTab) {
                            LuminaTab.CHAT -> ChatScreen(
                                viewModel = chatViewModel,
                                onCreatePhotoFromPrompt = { promptText ->
                                    studioViewModel.updatePrompt(promptText)
                                    currentTab = LuminaTab.STUDIO
                                }
                            )
                            LuminaTab.STUDIO -> StudioScreen(viewModel = studioViewModel)
                            LuminaTab.LIBRARY -> LibraryScreen(
                                user = user,
                                conversationCount = conversationCount,
                                photoCount = photoCount,
                                onOpenChat = { currentTab = LuminaTab.CHAT },
                                onOpenStudio = { currentTab = LuminaTab.STUDIO },
                                onSignOut = {
                                    signOut(credentialManager = credentialManager, scope = scope)
                                }
                            )
                        }
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        LuminaTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (currentTab) {
                        LuminaTab.CHAT -> ChatScreen(
                            viewModel = chatViewModel,
                            onCreatePhotoFromPrompt = { promptText ->
                                studioViewModel.updatePrompt(promptText)
                                currentTab = LuminaTab.STUDIO
                            }
                        )
                        LuminaTab.STUDIO -> StudioScreen(viewModel = studioViewModel)
                        LuminaTab.LIBRARY -> LibraryScreen(
                            user = user,
                            conversationCount = conversationCount,
                            photoCount = photoCount,
                            onOpenChat = { currentTab = LuminaTab.CHAT },
                            onOpenStudio = { currentTab = LuminaTab.STUDIO },
                            onSignOut = {
                                signOut(credentialManager = credentialManager, scope = scope)
                            }
                        )
                    }
                }
            }
        }
    }
}
