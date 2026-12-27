package com.waymark.tv.ui.overlay

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.waymark.tv.data.geo.LocationTagRepository
import com.waymark.tv.data.geo.PlaceSearchResult
import com.waymark.tv.data.geo.TagContext
import com.waymark.tv.data.geo.TagSaveResult
import com.waymark.tv.playback.PhotoDisplayInfo
import com.waymark.tv.playback.ResolvedSlide
import com.waymark.tv.playback.SlideshowController
import com.waymark.tv.ui.theme.WaymarkColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class TagFlowStep {
    QUICK_PICK,
    ONLINE_SEARCH,
    CONFIRM_SCOPE
}

private data class PendingPlaceSelection(
    val displayName: String,
    val latitude: Double?,
    val longitude: Double?
)

/**
 * Allows DreamService (which intercepts hardware Back in dispatchKeyEvent) to delegate
 * sub-step Back navigation cleanly into LocationTagSheet before closing it.
 */
class TagSheetBackDelegate {
    var handleBack: (() -> Boolean)? = null
}

/**
 * TV-native Alpine Ice Bottom-Dock Tag Location experience (960x540dp) with deterministic
 * D-pad focus routing:
 *  - Zero stray corner Back buttons (remote Back button steps backward cleanly)
 *  - Zero focus-trapping text inputs (DPAD_DOWN always jumps into results & hides IME; OK opens IME)
 *  - Zero focus loss when switching Left/Right on paired portraits
 *  - Crisp focusedScale = 1.0f with unmistakable Alpine Ice focus highlights
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun LocationTagSheet(
    slide: ResolvedSlide,
    controller: SlideshowController,
    repository: LocationTagRepository,
    backDelegate: TagSheetBackDelegate? = null,
    onTagApplied: (TagSaveResult) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    var selectedRightSide by remember(slide) {
        mutableStateOf(
            slide is ResolvedSlide.Paired &&
                !slide.left.locationLabel.isNullOrBlank() &&
                slide.right.locationLabel.isNullOrBlank()
        )
    }

    val targetPhotoInfo: PhotoDisplayInfo = remember(slide, selectedRightSide) {
        when (slide) {
            is ResolvedSlide.Single -> slide.photo
            is ResolvedSlide.Paired -> if (selectedRightSide) slide.right else slide.left
        }
    }

    val partnerPhotoInfo: PhotoDisplayInfo? = remember(slide, selectedRightSide) {
        when (slide) {
            is ResolvedSlide.Single -> null
            is ResolvedSlide.Paired -> if (selectedRightSide) slide.left else slide.right
        }
    }

    var step by remember(slide) { mutableStateOf(TagFlowStep.QUICK_PICK) }
    var tagContext by remember { mutableStateOf<TagContext?>(null) }
    var pendingPlace by remember { mutableStateOf<PendingPlaceSelection?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var usedOnlineSearch by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }

    // Explicit deterministic focus anchors for every step
    val leftSideFocus = remember { FocusRequester() }
    val rightSideFocus = remember { FocusRequester() }
    val quickSearchFocus = remember { FocusRequester() }
    val searchFieldFocus = remember { FocusRequester() }
    val saveCustomFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val confirmSingleFocus = remember { FocusRequester() }
    val confirmBatchFocus = remember { FocusRequester() }

    fun stepBack(): Boolean {
        return when (step) {
            TagFlowStep.ONLINE_SEARCH, TagFlowStep.CONFIRM_SCOPE -> {
                keyboardController?.hide()
                step = TagFlowStep.QUICK_PICK
                true
            }
            TagFlowStep.QUICK_PICK -> false
        }
    }

    BackHandler(enabled = step != TagFlowStep.QUICK_PICK) {
        stepBack()
    }

    DisposableEffect(backDelegate, step) {
        backDelegate?.handleBack = { stepBack() }
        onDispose { backDelegate?.handleBack = null }
    }

    // Load suggestions without unmounting the chip row (preserves D-pad focus!)
    LaunchedEffect(targetPhotoInfo.path) {
        tagContext = repository.buildTagContext(
            photoPath = targetPhotoInfo.path,
            currentResolvedLocation = targetPhotoInfo.locationLabel,
            pairedPartnerLocation = partnerPhotoInfo?.locationLabel,
            pairedPartnerLat = partnerPhotoInfo?.latitude,
            pairedPartnerLon = partnerPhotoInfo?.longitude,
            overridesStore = controller.currentOverridesStore
        )
    }

    // Deterministic initial focus whenever entering a step
    LaunchedEffect(step) {
        delay(40L)
        when (step) {
            TagFlowStep.QUICK_PICK -> runCatching { quickSearchFocus.requestFocus() }
            TagFlowStep.ONLINE_SEARCH -> runCatching { searchFieldFocus.requestFocus() }
            TagFlowStep.CONFIRM_SCOPE -> runCatching { confirmSingleFocus.requestFocus() }
        }
    }

    LaunchedEffect(searchQuery, step) {
        if (step != TagFlowStep.ONLINE_SEARCH) return@LaunchedEffect
        val trimmed = searchQuery.trim()
        if (trimmed.length < 2) {
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        delay(280L)
        val outcome = repository.searchPlaces(trimmed, limit = 8)
        searchResults = outcome.results
        usedOnlineSearch = outcome.usedOnline
        isSearching = false
    }

    fun executeSave(selection: PendingPlaceSelection?, batchSameDay: Boolean) {
        val ctx = tagContext ?: return
        if (isSaving) return
        isSaving = true
        keyboardController?.hide()
        scope.launch {
            val targets = if (batchSameDay && ctx.sameDayUntaggedPhotos.size > 1) {
                ctx.sameDayUntaggedPhotos
            } else {
                listOf(ctx.targetPhoto)
            }
            val result = repository.applyTag(
                photosToTag = targets,
                location = selection?.displayName,
                latitude = selection?.latitude,
                longitude = selection?.longitude,
                preferredOverridesPath = controller.currentOverridesStore.loadedFromPath,
                activeFolderPath = controller.currentFolderPath,
                usbRootPath = controller.currentUsbRootPath
            )
            controller.onLocationTagged(result.updatedPaths, result.appliedLocation)
            isSaving = false
            onTagApplied(result)
        }
    }

    fun handlePlaceChosen(name: String, lat: Double?, lon: Double?) {
        keyboardController?.hide()
        val selection = PendingPlaceSelection(name, lat, lon)
        val sameDayCount = tagContext?.sameDayUntaggedPhotos?.size ?: 1
        if (sameDayCount > 1) {
            pendingPlace = selection
            step = TagFlowStep.CONFIRM_SCOPE
        } else {
            executeSave(selection, batchSameDay = false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Paired Portrait On-Screen Target Highlight
        if (slide is ResolvedSlide.Paired && step != TagFlowStep.ONLINE_SEARCH) {
            Row(modifier = Modifier.fillMaxSize()) {
                val leftActive = !selectedRightSide
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (leftActive) Color.Transparent else Color(0x78000000))
                        .then(
                            if (leftActive) Modifier.border(3.5.dp, WaymarkColors.Accent)
                            else Modifier
                        )
                ) {
                    val leftLabel = slide.left.locationLabel ?: "No location"
                    SideBadge(
                        text = if (leftActive) "Target: Left · $leftLabel" else "Left · $leftLabel",
                        active = leftActive,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 20.dp, start = 22.dp)
                    )
                }

                Spacer(Modifier.width(4.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (!leftActive) Color.Transparent else Color(0x78000000))
                        .then(
                            if (!leftActive) Modifier.border(3.5.dp, WaymarkColors.Accent)
                            else Modifier
                        )
                ) {
                    val rightLabel = slide.right.locationLabel ?: "No location"
                    SideBadge(
                        text = if (!leftActive) "Target: Right · $rightLabel" else "Right · $rightLabel",
                        active = !leftActive,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 20.dp, end = 22.dp)
                    )
                }
            }
        }

        // 2. Backdrop Gradient / Scrim
        when (step) {
            TagFlowStep.QUICK_PICK, TagFlowStep.CONFIRM_SCOPE -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.45f to Color(0x28080A0D),
                                    1.0f to Color(0xDE080A0D)
                                )
                            )
                        )
                )
            }
            TagFlowStep.ONLINE_SEARCH -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xBA080A0D))
                )
            }
        }

        // Top-left subtle paused pill
        if (slide is ResolvedSlide.Single || step == TagFlowStep.ONLINE_SEARCH) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 24.dp, start = 36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xBD0E1117))
                    .border(1.dp, WaymarkColors.BorderSubtle, RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "⏸ Slideshow paused while tagging",
                    color = WaymarkColors.TextPrimary.copy(alpha = 0.86f),
                    fontSize = 12.sp
                )
            }
        }

        // 3. Active Step Surface
        when (step) {
            TagFlowStep.QUICK_PICK -> {
                val activeSideFocus = if (selectedRightSide) rightSideFocus else leftSideFocus

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 32.dp, end = 32.dp, bottom = 22.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(WaymarkColors.GlassPanel)
                        .border(1.dp, WaymarkColors.BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header (non-focusable text on right so ▲/▼ never jumps to a corner!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(WaymarkColors.AccentSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = WaymarkColors.Accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (slide is ResolvedSlide.Paired) {
                                        "Tagging ${if (selectedRightSide) "Right" else "Left"} Photo"
                                    } else {
                                        "Tag Photo Location"
                                    },
                                    color = WaymarkColors.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val subtitle = listOfNotNull(
                                    targetPhotoInfo.dateLabel,
                                    targetPhotoInfo.deviceName,
                                    targetPhotoInfo.locationLabel ?: "Currently untagged"
                                ).joinToString(" · ")
                                Text(
                                    text = subtitle,
                                    color = WaymarkColors.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Text(
                            text = "◀ ▶ Pick · OK Select · Back Close",
                            color = WaymarkColors.TextMuted,
                            fontSize = 11.5.sp
                        )
                    }

                    // Paired Portrait Left/Right row placed directly ABOVE chips on the left
                    if (slide is ResolvedSlide.Paired) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DockSmallPill(
                                label = if (slide.left.locationLabel.isNullOrBlank()) "Left Photo (No loc)" else "Left Photo",
                                selected = !selectedRightSide,
                                onClick = { selectedRightSide = false },
                                modifier = Modifier
                                    .focusRequester(leftSideFocus)
                                    .focusProperties {
                                        right = rightSideFocus
                                        down = quickSearchFocus
                                    }
                            )
                            DockSmallPill(
                                label = if (slide.right.locationLabel.isNullOrBlank()) "Right Photo (No loc)" else "Right Photo",
                                selected = selectedRightSide,
                                onClick = { selectedRightSide = true },
                                modifier = Modifier
                                    .focusRequester(rightSideFocus)
                                    .focusProperties {
                                        left = leftSideFocus
                                        down = quickSearchFocus
                                    }
                            )
                        }
                    }

                    // Single Clean Horizontal Row of 1-Click Chips (stays mounted — zero focus loss!)
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item(key = "search_online") {
                            Surface(
                                onClick = {
                                    searchQuery = ""
                                    searchResults = emptyList()
                                    step = TagFlowStep.ONLINE_SEARCH
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .focusRequester(quickSearchFocus)
                                    .then(
                                        if (slide is ResolvedSlide.Paired) {
                                            Modifier.focusProperties { up = activeSideFocus }
                                        } else Modifier
                                    ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = WaymarkColors.AccentSoft,
                                    focusedContainerColor = WaymarkColors.Accent,
                                    contentColor = WaymarkColors.Accent,
                                    focusedContentColor = WaymarkColors.AccentText
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = Border(BorderStroke(1.dp, WaymarkColors.Accent.copy(alpha = 0.6f))),
                                    focusedBorder = Border(BorderStroke(2.5.dp, Color.White))
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = "Search any place...",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        items(
                            items = tagContext?.suggestions.orEmpty(),
                            key = { "${it.badge}:${it.label}" }
                        ) { suggestion ->
                            val badgeColor = when (suggestion.badge) {
                                "Paired photo", "Same day" -> WaymarkColors.Success
                                "±3 days" -> WaymarkColors.Accent
                                else -> WaymarkColors.TextSecondary
                            }
                            Surface(
                                onClick = {
                                    handlePlaceChosen(
                                        name = suggestion.label,
                                        lat = suggestion.latitude,
                                        lon = suggestion.longitude
                                    )
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .then(
                                        if (slide is ResolvedSlide.Paired) {
                                            Modifier.focusProperties { up = activeSideFocus }
                                        } else Modifier
                                    ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = Color(0x14FFFFFF),
                                    focusedContainerColor = Color(0x36FFFFFF)
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
                                    focusedBorder = Border(BorderStroke(2.2.dp, WaymarkColors.Accent))
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = suggestion.label,
                                        color = WaymarkColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = suggestion.badge,
                                        color = badgeColor,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        if (tagContext?.hasManualTag == true) {
                            item(key = "remove_tag") {
                                Surface(
                                    onClick = { executeSave(selection = null, batchSameDay = false) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .then(
                                            if (slide is ResolvedSlide.Paired) {
                                                Modifier.focusProperties { up = activeSideFocus }
                                            } else Modifier
                                        ),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = WaymarkColors.Warning.copy(alpha = 0.14f),
                                        focusedContainerColor = WaymarkColors.Warning,
                                        contentColor = WaymarkColors.Warning,
                                        focusedContentColor = WaymarkColors.AccentText
                                    ),
                                    border = ClickableSurfaceDefaults.border(
                                        focusedBorder = Border(BorderStroke(2.dp, Color.White))
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Remove Tag",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            TagFlowStep.ONLINE_SEARCH -> {
                val trimmedQuery = searchQuery.trim()
                val hasResults = searchResults.isNotEmpty()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 64.dp, end = 64.dp, top = 74.dp, bottom = 22.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(WaymarkColors.GlassPanel)
                        .border(1.dp, WaymarkColors.BorderSubtle, RoundedCornerShape(22.dp))
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header (zero stray corner button; physical Back returns to Quick Pick)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Search Location Online",
                                color = WaymarkColors.TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(WaymarkColors.SuccessSoft)
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (usedOnlineSearch) {
                                        "● OpenStreetMap Online + Offline Fallback"
                                    } else {
                                        "● Offline City Index"
                                    },
                                    color = WaymarkColors.Success,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Text(
                            text = "OK Type · ▼ Results · Back Return",
                            color = WaymarkColors.TextMuted,
                            fontSize = 11.5.sp
                        )
                    }

                    // Search Bar with explicit D-pad escape keys (NEVER traps DPAD_DOWN!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = WaymarkColors.Accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "Press OK to type city, park, beach, or landmark...",
                                    fontSize = 13.sp,
                                    color = WaymarkColors.TextMuted
                                )
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboardController?.hide()
                                    if (hasResults) {
                                        runCatching { firstResultFocus.requestFocus() }
                                    } else if (trimmedQuery.isNotEmpty()) {
                                        runCatching { saveCustomFocus.requestFocus() }
                                    }
                                }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = WaymarkColors.TextPrimary,
                                unfocusedTextColor = WaymarkColors.TextPrimary,
                                focusedBorderColor = WaymarkColors.Accent,
                                unfocusedBorderColor = WaymarkColors.BorderSubtle,
                                cursorColor = WaymarkColors.Accent,
                                focusedContainerColor = Color(0x1EFFFFFF),
                                unfocusedContainerColor = Color(0x0DFFFFFF)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(searchFieldFocus)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) {
                                        return@onPreviewKeyEvent false
                                    }
                                    when (keyEvent.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            keyboardController?.hide()
                                            if (hasResults) {
                                                runCatching { firstResultFocus.requestFocus() }
                                                true
                                            } else if (trimmedQuery.isNotEmpty()) {
                                                runCatching { saveCustomFocus.requestFocus() }
                                                true
                                            } else {
                                                true
                                            }
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            if (trimmedQuery.isNotEmpty()) {
                                                keyboardController?.hide()
                                                runCatching { saveCustomFocus.requestFocus() }
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                        KeyEvent.KEYCODE_ENTER -> {
                                            keyboardController?.show()
                                            false
                                        }
                                        else -> false
                                    }
                                }
                        )

                        if (trimmedQuery.isNotEmpty()) {
                            Surface(
                                onClick = { handlePlaceChosen(trimmedQuery, null, null) },
                                modifier = Modifier
                                    .height(52.dp)
                                    .focusRequester(saveCustomFocus)
                                    .focusProperties {
                                        left = searchFieldFocus
                                        if (hasResults) down = firstResultFocus
                                    },
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = WaymarkColors.AccentSoft,
                                    focusedContainerColor = WaymarkColors.Accent,
                                    contentColor = WaymarkColors.Accent,
                                    focusedContentColor = WaymarkColors.AccentText
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = Border(BorderStroke(1.dp, WaymarkColors.Accent.copy(alpha = 0.6f))),
                                    focusedBorder = Border(BorderStroke(2.2.dp, Color.White))
                                )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Save \"$trimmedQuery\"",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // 2-Column Rich Results Grid
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        when {
                            isSearching -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        strokeWidth = 2.5.dp,
                                        color = WaymarkColors.Accent
                                    )
                                }
                            }

                            trimmedQuery.length < 2 -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Press OK on the search box above to type any city, park, beach, or landmark.",
                                        color = WaymarkColors.TextSecondary,
                                        fontSize = 13.5.sp
                                    )
                                }
                            }

                            searchResults.isEmpty() -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "No matches found — press ▶ Right to Save \"$trimmedQuery\" as a custom place.",
                                        color = WaymarkColors.TextSecondary,
                                        fontSize = 13.5.sp
                                    )
                                }
                            }

                            else -> {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(
                                        items = searchResults,
                                        key = { _, item -> "${item.displayName}:${item.latitude}:${item.longitude}" }
                                    ) { idx, place ->
                                        Surface(
                                            onClick = {
                                                handlePlaceChosen(
                                                    name = place.displayName,
                                                    lat = place.latitude,
                                                    lon = place.longitude
                                                )
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .then(if (idx == 0) Modifier.focusRequester(firstResultFocus) else Modifier)
                                                .then(
                                                    if (idx < 2) {
                                                        Modifier.focusProperties { up = searchFieldFocus }
                                                    } else Modifier
                                                ),
                                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                                            colors = ClickableSurfaceDefaults.colors(
                                                containerColor = Color(0x14FFFFFF),
                                                focusedContainerColor = Color(0x36FFFFFF)
                                            ),
                                            border = ClickableSurfaceDefaults.border(
                                                border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
                                                focusedBorder = Border(BorderStroke(2.2.dp, WaymarkColors.Accent))
                                            )
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = place.displayName,
                                                        color = WaymarkColors.TextPrimary,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (place.subtitle.isNotBlank()) {
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(
                                                            text = place.subtitle,
                                                            color = WaymarkColors.TextSecondary,
                                                            fontSize = 11.5.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.width(10.dp))
                                                Column(
                                                    horizontalAlignment = Alignment.End,
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(WaymarkColors.AccentSoft)
                                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = place.category,
                                                            color = WaymarkColors.Accent,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    }
                                                    if (place.latitude != null && place.longitude != null) {
                                                        Text(
                                                            text = "GPS ✓",
                                                            color = WaymarkColors.Success,
                                                            fontSize = 10.sp,
                                                            fontFamily = FontFamily.Monospace
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "Picking a match saves both the English place name and its GPS coordinates to USB + TV.",
                        color = WaymarkColors.TextMuted,
                        fontSize = 11.5.sp
                    )
                }
            }

            TagFlowStep.CONFIRM_SCOPE -> {
                val chosen = pendingPlace
                val totalSameDay = tagContext?.sameDayUntaggedPhotos?.size ?: 1
                val otherCount = (totalSameDay - 1).coerceAtLeast(0)
                val dateStr = targetPhotoInfo.dateLabel ?: "this day"

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 88.dp, end = 88.dp, bottom = 26.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(WaymarkColors.GlassPanel)
                        .border(1.dp, WaymarkColors.BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "APPLY LOCATION TAG",
                                color = WaymarkColors.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.2.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = chosen?.displayName.orEmpty(),
                                color = WaymarkColors.TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "$otherCount other untagged photos were also taken on $dateStr. Already-geotagged photos won't be changed.",
                                color = WaymarkColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Text(
                            text = "Back to change",
                            color = WaymarkColors.TextMuted,
                            fontSize = 11.5.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            onClick = { executeSave(chosen, batchSameDay = false) },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(confirmSingleFocus)
                                .focusProperties { right = confirmBatchFocus },
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = WaymarkColors.AccentSoft,
                                focusedContainerColor = WaymarkColors.Accent,
                                contentColor = WaymarkColors.TextPrimary,
                                focusedContentColor = WaymarkColors.AccentText
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, WaymarkColors.Accent.copy(alpha = 0.5f))),
                                focusedBorder = Border(BorderStroke(2.5.dp, Color.White))
                            )
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                                Text(
                                    text = "Just this photo",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Tag only ${targetPhotoInfo.fileName} · Saves to USB + TV",
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            onClick = { executeSave(chosen, batchSameDay = true) },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(confirmBatchFocus)
                                .focusProperties { left = confirmSingleFocus },
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color(0x14FFFFFF),
                                focusedContainerColor = WaymarkColors.Accent,
                                contentColor = WaymarkColors.TextPrimary,
                                focusedContentColor = WaymarkColors.AccentText
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
                                focusedBorder = Border(BorderStroke(2.5.dp, Color.White))
                            )
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                                Text(
                                    text = "All $totalSameDay untagged from $dateStr",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Batch-tag the whole day in one click · USB + TV",
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SideBadge(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xD60E1117))
            .border(
                width = 1.dp,
                color = if (active) WaymarkColors.Accent else WaymarkColors.BorderSubtle,
                shape = RoundedCornerShape(999.dp)
            )
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            color = if (active) WaymarkColors.Accent else WaymarkColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DockSmallPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) WaymarkColors.AccentSoft else Color(0x14FFFFFF),
            focusedContainerColor = WaymarkColors.Accent,
            contentColor = if (selected) WaymarkColors.Accent else WaymarkColors.TextPrimary,
            focusedContentColor = WaymarkColors.AccentText
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(
                    1.dp,
                    if (selected) WaymarkColors.Accent else WaymarkColors.BorderSubtle
                )
            ),
            focusedBorder = Border(BorderStroke(2.dp, Color.White))
        )
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}
