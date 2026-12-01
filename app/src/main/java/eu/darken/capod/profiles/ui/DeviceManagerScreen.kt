package eu.darken.capod.profiles.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleGroupedSection
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.ReorderableAutoScroll
import eu.darken.capod.common.compose.plus
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.compose.rememberReorderableState
import eu.darken.capod.common.compose.reorderableItemModifier
import eu.darken.capod.common.error.ErrorEventHandler
import eu.darken.capod.common.navigation.NavigationEventHandler
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.artwork
import eu.darken.capod.profiles.core.DeviceProfile
import eu.darken.capod.profiles.core.ProfileId

@Composable
fun DeviceManagerScreenHost(vm: DeviceManagerViewModel = hiltViewModel()) {
    ErrorEventHandler(vm)
    NavigationEventHandler(vm)

    val state by vm.state.collectAsStateWithLifecycle(initialValue = null)
    state?.let {
        DeviceManagerScreen(
            state = it,
            onBack = { vm.navUp() },
            onAddDevice = { vm.onAddDevice() },
            onEditProfile = { profile -> vm.onEditProfile(profile) },
            onDeviceSettings = { profile -> vm.onDeviceSettings(profile) },
            onReorder = { ids -> vm.onReorder(ids) },
        )
    }
}

@Composable
fun DeviceManagerScreen(
    state: DeviceManagerViewModel.State,
    onBack: () -> Unit,
    onAddDevice: () -> Unit,
    onEditProfile: (DeviceProfile) -> Unit,
    onDeviceSettings: (DeviceProfile) -> Unit = {},
    onReorder: (List<ProfileId>) -> Unit = {},
) {
    val palette = AppleTokens.palette
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableState(lazyListState, state.profiles) { it.id }

    LaunchedEffect(state.profiles) {
        reorderableState.syncItems(state.profiles)
    }

    ReorderableAutoScroll(reorderableState)

    Scaffold(
        containerColor = palette.canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = palette.canvas,
                    titleContentColor = palette.primaryInk,
                    navigationIconContentColor = palette.primaryInk,
                ),
                title = {
                    Text(
                        text = stringResource(R.string.settings_devices_label),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddDevice,
                containerColor = palette.accent,
                contentColor = Color.White,
                shape = CircleShape,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.profiles_add_action),
                )
            }
        },
    ) { innerPadding ->
        if (state.profiles.isEmpty()) {
            EmptyState(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.canvas)
                    .padding(innerPadding),
                onAddDevice = onAddDevice,
            )
        } else {
            val showDragHandles = reorderableState.items.size >= 2
            LazyColumn(
                state = lazyListState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.canvas),
                contentPadding = innerPadding + PaddingValues(top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(
                    items = reorderableState.items,
                    key = { _, profile -> profile.id },
                ) { index, profile ->
                    val isDraggingThis = reorderableState.draggedIndex == index
                    ProfileRow(
                        modifier = Modifier
                            .then(if (!isDraggingThis) Modifier.animateItem() else Modifier)
                            .then(
                                reorderableItemModifier(
                                    state = reorderableState,
                                    index = index,
                                    item = profile,
                                    enabled = showDragHandles,
                                    onReorder = { reordered -> onReorder(reordered.map { it.id }) },
                                )
                            ),
                        profile = profile,
                        onClick = { if (!reorderableState.isDragging) onEditProfile(profile) },
                        onDeviceSettings = { onDeviceSettings(profile) },
                        showDragHandle = showDragHandles,
                    )
                }

                if (state.profiles.size >= 2) {
                    item(key = "priority_hint") {
                        PriorityHint()
                    }
                }
            }
        }
    }
}

@Preview2
@Composable
private fun DeviceManagerScreenWithProfilesPreview() = PreviewWrapper {
    DeviceManagerScreen(
        state = DeviceManagerViewModel.State(
            profiles = listOf(
                MockPodDataProvider.profile("Work AirPods", PodModel.AIRPODS_PRO2),
                MockPodDataProvider.profile("AirPods Max", PodModel.AIRPODS_MAX),
                MockPodDataProvider.profile("Gym Beats", PodModel.POWERBEATS_PRO),
            ),
        ),
        onBack = {},
        onAddDevice = {},
        onEditProfile = {},
    )
}

@Preview2
@Composable
private fun DeviceManagerScreenEmptyPreview() = PreviewWrapper {
    DeviceManagerScreen(
        state = DeviceManagerViewModel.State(profiles = emptyList()),
        onBack = {},
        onAddDevice = {},
        onEditProfile = {},
    )
}

@Composable
private fun EmptyState(
    modifier: Modifier = Modifier,
    onAddDevice: () -> Unit,
) {
    val palette = AppleTokens.palette
    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppleGroupedSection {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.profiles_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primaryInk,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.profiles_empty_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryInk,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onAddDevice,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.profiles_add_action),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileRow(
    modifier: Modifier = Modifier,
    profile: DeviceProfile,
    onClick: () -> Unit,
    onDeviceSettings: () -> Unit = {},
    showDragHandle: Boolean = false,
) {
    val palette = AppleTokens.palette
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        color = palette.cardSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(profile.model.artwork.hero),
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                contentScale = ContentScale.Fit,
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = profile.model.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.recessedTrack),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(onClick = onDeviceSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.device_settings_open_cd),
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (showDragHandle) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.profiles_drag_handle_description),
                    modifier = Modifier
                        .size(44.dp)
                        .padding(10.dp),
                    tint = palette.tertiaryInk,
                )
            }
        }
    }
}

@Composable
private fun PriorityHint() {
    Text(
        text = stringResource(R.string.profiles_priority_hint),
        style = MaterialTheme.typography.bodySmall,
        color = AppleTokens.palette.secondaryInk,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
    )
}
