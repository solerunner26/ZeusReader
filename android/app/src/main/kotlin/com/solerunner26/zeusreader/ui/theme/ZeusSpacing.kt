package com.solerunner26.zeusreader.ui.theme

import androidx.compose.ui.unit.dp

/** Sunset spacing (4dp grid) + layout constants. Screens never use raw `.dp`. */
object ZeusSpacing {
    val none = 0.dp
    val hairline = 1.dp
    val xxs = 2.dp
    val xs = 4.dp
    val xsPlus = 6.dp
    val sm = 8.dp
    val smPlus = 10.dp
    val md = 12.dp
    val mdPlus = 14.dp
    val lg = 16.dp
    val gutter = 18.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val huge = 40.dp
    val giant = 56.dp
    val section = 16.dp
    val cardPadding = 16.dp
    val navHeight = 74.dp
    val navInset = 14.dp
    /** navHeight + inset + breathing room. Add the navigation-bar inset on top (see `rememberNavClearance`). */
    val navClearance = 100.dp
    val touchMin = 48.dp
    val primaryButtonHeight = 54.dp
    val secondaryButtonHeight = 48.dp
    val pillButtonHeight = 38.dp
    val chipHeight = 36.dp
    val inputHeight = 52.dp
    val topBarHeight = 56.dp
    val borderWidth = 1.dp
    val neonBorderWidth = 1.5.dp
    val selectedBorderWidth = 2.dp
}

/** Fixed component sizes (icons, covers, rings, artifacts…). */
object ZeusSizes {
    val iconXs = 14.dp
    val iconSm = 16.dp
    val iconMd = 20.dp
    val iconLg = 24.dp
    val iconXl = 32.dp
    val avatar = 44.dp
    val avatarXl = 92.dp
    /** Round PIN-pad key (well above the 48dp touch minimum). */
    val pinKey = 72.dp
    val iconBox = 42.dp
    val iconBoxSmall = 34.dp
    val quickTile = 54.dp
    val navPillWidth = 52.dp
    val navPillHeight = 30.dp
    val dayDot = 38.dp
    val optionBadge = 32.dp
    val radio = 22.dp
    val swatch = 46.dp
    val coverSmallWidth = 62.dp
    val coverSmallHeight = 90.dp
    val coverShelfWidth = 92.dp
    val gridCoverMin = 148.dp
    val gridCoverCompact = 100.dp
    val heroMinHeight = 178.dp
    val heroMascot = 132.dp
    val mascotLarge = 176.dp
    val mascotMedium = 104.dp
    val trophy = 150.dp
    val stage = 250.dp
    val navCenter = 56.dp
    val ring = 150.dp
    val ringStroke = 14.dp
    val ringSmall = 62.dp
    val ringSmallStroke = 7.dp
    val progressTrack = 8.dp
    val progressThin = 6.dp
    val artifactSmall = 34.dp
    val artifactMedium = 44.dp
    val flameHero = 96.dp
    val sheetHandleWidth = 42.dp
    val sheetHandleHeight = 5.dp
    val sheetMaxList = 420.dp
    val contentMaxWidth = 600.dp
    val readerMaxWidth = 720.dp
    /** Comfortable reading measure (~65–75 characters at body size; guidance: cap lines near 80 chars). */
    val readingMeasure = 640.dp
    /** Finger-sized hit area for small drag handles (visual stays smaller). */
    val handleTouch = 44.dp
    val emptyIcon = 72.dp
    val waveformHeight = 64.dp
    val waveformBar = 4.dp
    val playButton = 76.dp
    val skipButton = 56.dp
    val wordCardMinHeight = 300.dp
    val wordBubbleWidth = 316.dp
    val wordBubbleMaxHeight = 340.dp
    val wordBubbleGap = 8.dp
    val quoteCardMinHeight = 168.dp
    val collectionTileWidth = 150.dp
    val collectionTileHeight = 96.dp
    val calendarRing = 38.dp
    val calendarRingStroke = 3.dp
    val selectionHandle = 22.dp
    val selectionBarHeight = 52.dp
    val toolbarDot = 36.dp
    val shelfCarouselHeight = 260.dp
    val shelfCarouselItem = 176.dp
    val quoteRingHeight = 380.dp
    val quoteRingCardWidth = 232.dp
    val quoteRingCardHeight = 300.dp
    val edgeZoneWidth = 64.dp
    val brightnessZoneWidth = 28.dp
    val ribbonWidth = 24.dp
    val ribbonHeightIdle = 40.dp
    val ribbonHeightActive = 64.dp
    val foreEdgeVisual = 12.dp
    val foreEdgePadding = 32.dp
    val marginMarkWidth = 4.dp
    val marginMarkHeight = 36.dp
    val focusBandHeight = 84.dp
    val vignetteHeight = 96.dp
    val confettiPiece = 8.dp
    val elevationNone = 0.dp
    val shadowCard = 14.dp
    val shadowLift = 22.dp
    val shadowGlow = 26.dp
    val shadowSoft = shadowCard
}
