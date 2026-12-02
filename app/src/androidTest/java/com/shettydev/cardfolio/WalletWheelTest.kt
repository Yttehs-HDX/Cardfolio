package com.shettydev.cardfolio

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
private val wheelCopyTag = Regex("""wheel-copy-(-?\d+)""")


class WalletWheelTest {
    @get:Rule val compose = createComposeRule()
    private fun tag(tag: String) = compose.onNode(
        hasTestTag(tag) and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)),
        useUnmergedTree = true,
    )
    private fun tags(matcher: SemanticsMatcher): SemanticsNodeInteractionCollection =
        compose.onAllNodes(matcher, useUnmergedTree = true)
    private fun copyTag(copyId: Int) = compose.onNodeWithTag("wheel-copy-$copyId", useUnmergedTree = true)
    private fun copies() = tags(SemanticsMatcher("Wheel copy") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.matches(wheelCopyTag) == true
    }).fetchSemanticsNodes()

    private fun interactiveCards() = copies().filter { it.config.getOrNull(SemanticsProperties.Selected) != null }

    private fun assertInteractiveCards(count: Int) {
        val interactive = interactiveCards()
        assertEquals(count, interactive.size)
        assertEquals((0 until count).map { "wheel-$it" }.toSet(), interactive.map { node ->
            node.children.single().config[SemanticsProperties.TestTag]
        }.toSet())
        assertEquals(1, interactive.count { it.config[SemanticsProperties.Selected] })
    }

    private fun cards(count: Int = 8) = (0 until count).map {
        val id = "wheel-$it"
        DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
    }

    private fun content(): @Composable (DisplayCard) -> Unit = { card ->
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(BankCardAspectRatio)
                .testTag(card.entry.id)
                .background(if (card.entry.id == "wheel-0") Color(0xFF2F6FED) else Color(0xFFE5484D)),
        )
    }

    private fun exposedTip(exposed: Rect, active: Rect, angle: Float): Offset {
        val radians = Math.toRadians(angle.toDouble())
        val cos = cos(radians).toFloat()
        val sin = sin(radians).toFloat()
        val dx = -active.width * .9f
        val dy = if (angle > 0f) -active.height * .45f else active.height * .45f
        val tip = Offset(
            active.right + dx * cos - dy * sin,
            active.center.y + dx * sin + dy * cos,
        )
        assertTrue("tap point is inside the exposed blade", exposed.contains(tip))
        assertTrue("tap point is outside the unobstructed active card", !active.contains(tip))
        return tip
    }

    private fun accessibilityWheel() =
        compose.onNode(hasContentDescription("卡片以右边界中点为轴，向两侧呈闭合的扇叶循环展开；上下滑动旋转", substring = true))
    private fun selectedCardTag(): String {
        val selected = compose.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Selected, true),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().single()
        return selected.children.map { it.config[SemanticsProperties.TestTag] }.single { it.startsWith("wheel-") || it == "extra" }
    }
    private fun swipeVertically(distance: Float) {
        compose.onNodeWithTag("wheel").performTouchInput {
            swipe(center, center + Offset(0f, distance), durationMillis = 180)
        }
        compose.mainClock.advanceTimeBy(1000)
    }

    @Test fun verticalSwipesFollowFingerDirection() {
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        swipeVertically(-100f)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 2 张，共 8 张；上下滑动旋转")
        )
        swipeVertically(100f)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 1 张，共 8 张；上下滑动旋转")
        )
        swipeVertically(100f)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
    }

    @Test fun adjacentCardFollowsFingerContinuouslyBeforeRelease() {
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        val idle = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("wheel").performTouchInput {
            down(center)
            moveBy(Offset(0f, -48f * compose.density.density))
        }
        val first = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        assertTrue("adjacent card follows the first upward move before release", first.center.y < idle.center.y - 2f)
        compose.onNodeWithTag("wheel").performTouchInput {
            moveBy(Offset(0f, -48f * compose.density.density))
        }
        val second = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        assertTrue("adjacent card keeps following before release", second.center.y < first.center.y - 2f)
    }

    @Test fun dragAcrossWindowSeamMovesSharedCardsContinuously() {
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        compose.waitForIdle()
        save(compose.onRoot().captureToImage().asAndroidBitmap(), "seam-idle.png")
        val active = copyTag(0).fetchSemanticsNode().boundsInRoot
        val maxDisplacement = active.width / 4f
        var previous = copyBounds()
        var membershipChanged = false
        var changeFrameSaved = false
        compose.onNodeWithTag("wheel").performTouchInput { down(center) }
        repeat(30) {
            compose.onNodeWithTag("wheel").performTouchInput {
                moveBy(Offset(0f, 8f * compose.density.density))
            }
            compose.mainClock.advanceTimeBy(16)
            compose.waitForIdle()
            val current = copyBounds()
            assertEquals("nineteen rendered copies", 19, current.size)
            assertInteractiveCards(8)
            if (current.keys != previous.keys) {
                membershipChanged = true
                if (!changeFrameSaved) {
                    save(compose.onRoot().captureToImage().asAndroidBitmap(), "seam-first-change.png")
                    changeFrameSaved = true
                }
            }
            current.forEach { (copyId, center) ->
                val before = previous[copyId] ?: return@forEach
                val displacement = (center - before).getDistance()
                assertTrue("shared copy $copyId moved $displacement px", displacement <= maxDisplacement)
            }
            previous = current
        }
        compose.onNodeWithTag("wheel").performTouchInput { up() }
        compose.waitForIdle()
        assertTrue("drag crosses a copy-window membership seam", membershipChanged)
        save(compose.onRoot().captureToImage().asAndroidBitmap(), "seam-final.png")
    }

    private fun copyBounds(): Map<Int, Offset> = copies().let { nodes ->
        compose.runOnIdle {
            nodes.associate { node ->
                val copyId = node.config[SemanticsProperties.TestTag].removePrefix("wheel-copy-").toInt()
                val coordinates = node.layoutInfo.coordinates
                copyId to coordinates.localToRoot(Offset(coordinates.size.width / 2f, coordinates.size.height / 2f))
            }.also { assertEquals(nodes.size, it.size) }
        }
    }

    @Test fun visibleCopyKeepsAccessibilityWhenItsDuplicateFadesIn() {
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        compose.onNodeWithTag("wheel").performTouchInput {
            down(center)
            moveBy(Offset(0f, -30.dp.toPx()))
        }
        assertEquals((-8..10).toSet(), copyBounds().keys)
        copyTag(2).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
        copyTag(-6).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        copyTag(10).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        assertInteractiveCards(8)
        compose.onNodeWithTag("wheel").performTouchInput { cancel() }
    }

    @Test fun fanClearsHorizontalEdgesAndKeepsHitMappingAfterResize() {
        var height by mutableStateOf(1f)
        val opened = mutableListOf<String>()
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                MaterialTheme {
                    WalletWheel(cards(), Modifier.testTag("wheel").fillMaxHeight(height),
                        onOpen = { opened += it.entry.id }, content = content())
                }
            }
        }
        val wheel = compose.onNodeWithTag("wheel")
        fun assertFanClearsEdges() {
            val root = wheel.fetchSemanticsNode().boundsInRoot
            val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
            val right = root.right - with(compose.density) { 16.dp.toPx() }
            assertEquals("active right edge uses the inset pivot", right, active.right, 2f)
            assertEquals("active card keeps its aspect ratio", active.width / BankCardAspectRatio, active.height, 2f)
            assertInteractiveCards(8)
            val nodes = copies()
            assertEquals(19, nodes.size)
            compose.runOnIdle {
                for (node in nodes) {
                    val coordinates = node.layoutInfo.coordinates
                    for (x in listOf(0f, coordinates.size.width.toFloat())) {
                        for (y in listOf(0f, coordinates.size.height.toFloat())) {
                            val corner = coordinates.localToRoot(Offset(x, y))
                            assertTrue("copy ${node.id} cuts the upper edge at $corner", corner.y > root.top)
                            assertTrue("copy ${node.id} cuts the lower edge at $corner", corner.y < root.bottom)
                        }
                    }
                }
            }
        }
        assertFanClearsEdges()
        compose.runOnIdle { height = 0.66f }
        assertFanClearsEdges()
        val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        val root = wheel.fetchSemanticsNode().boundsInRoot
        val upperHalf = Offset(active.center.x - root.left, active.top + active.height / 4f - root.top)
        wheel.performTouchInput { click(upperHalf) }
        compose.runOnIdle { assertEquals(listOf("wheel-0"), opened) }
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test fun sharedCardFacesStayInsideWheelViewport() {
        val faceColor = Color.Magenta
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                SharedTransitionLayout(Modifier.fillMaxSize().testTag("wallet").background(Color.Black)) {
                    AnimatedContent(targetState = Unit) {
                        WalletWheel(cards(), Modifier.testTag("wheel").fillMaxHeight(0.7f), onOpen = {}) { card ->
                            val shared = if (LocalCardCanShare.current) {
                                Modifier.sharedElement(rememberSharedContentState("card:${card.entry.id}"), this@AnimatedContent)
                            } else Modifier
                            Box(shared.fillMaxWidth().aspectRatio(BankCardAspectRatio).background(faceColor))
                        }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(300)
        val wallet = compose.onNodeWithTag("wallet")
        val wheel = compose.onNodeWithTag("wheel")
        repeat(3) { selection ->
            val wheelBounds = wheel.fetchSemanticsNode().boundsInRoot
            val walletBounds = wallet.fetchSemanticsNode().boundsInRoot
            val image = wallet.captureToImage().asAndroidBitmap()
            val width = image.width
            val bottom = (wheelBounds.bottom - walletBounds.top).toInt()
            val pixels = IntArray(width * (image.height - bottom))
            image.getPixels(pixels, 0, width, 0, bottom, width, image.height - bottom)
            val escaped = pixels.count { it == faceColor.toArgb() }
            assertEquals("card-face pixels below Wheel after $selection swipes", 0, escaped)
            val active = copies().single { it.config.getOrNull(SemanticsProperties.Selected) == true }.boundsInRoot
            assertEquals("active face is still visible", faceColor.toArgb(), image.getPixel(
                (active.center.x - walletBounds.left).toInt(), (active.center.y - walletBounds.top).toInt(),
            ))
            if (selection < 2) swipeVertically(-56f * compose.density.density)
        }
    }

    @Test fun insufficientCardsUseCarouselWithoutDuplicatingOrReordering() {
        val cards = cards(WheelMath.MIN_CARDS - 1)
        val rendered = mutableListOf<DisplayCard>()
        compose.setContent {
            MaterialTheme {
                WalletWheel(cards, Modifier.testTag("wheel"), onOpen = {}) { card ->
                    rendered += card
                    Box(Modifier.fillMaxWidth().aspectRatio(BankCardAspectRatio).testTag(card.entry.id))
                }
            }
        }
        compose.waitForIdle()
        assertTrue(rendered.size == cards.size && rendered.all { item -> cards.any { it === item } })
        assertEquals(cards.map { it.entry.id }, rendered.map { it.entry.id })
        compose.onNodeWithContentDescription("第 1 页，共 6 页").assertIsDisplayed()
        save(compose.onRoot().captureToImage().asAndroidBitmap(), "pinwheel-carousel-fallback.png")
    }

    @Test fun exactMinimumAndAboveMinimumUseWheel() {
        val exact = cards(WheelMath.MIN_CARDS)
        var current by mutableStateOf(exact)
        val rendered = mutableListOf<DisplayCard>()
        compose.setContent {
            MaterialTheme {
                WalletWheel(current, Modifier.testTag("wheel"), onOpen = {}) { card ->
                    rendered += card
                    Box(Modifier.fillMaxWidth().aspectRatio(BankCardAspectRatio).testTag(card.entry.id))
                }
            }
        }
        compose.waitForIdle()
        assertEquals(exact.toSet(), rendered.toSet())
        assertEquals(19, copyBounds().size)
        assertInteractiveCards(7)

        val above = cards(19)
        rendered.clear()
        current = above
        compose.waitForIdle()
        assertTrue(rendered.isNotEmpty() && rendered.all { item -> above.any { it === item } })
        assertEquals(above.map { it.entry.id }, current.map { it.entry.id })
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 1 张，共 ${above.size} 张；上下滑动旋转")
        )
        assertEquals(19, copyBounds().size)
        assertInteractiveCards(19)
    }

    @Test fun exposedCardSelectsImmediatelyOnDownAndDragStillTracks() {
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        compose.mainClock.advanceTimeBy(1000)
        val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        val exposed = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        val tip = exposedTip(exposed, active, -10f)
        compose.onNodeWithTag("wheel").performTouchInput { down(tip) }
        compose.mainClock.advanceTimeBy(80)
        assertEquals("selection starts before release", "wheel-1", selectedCardTag())
        compose.onNodeWithTag("wheel").performTouchInput {
            moveBy(Offset(0f, -100f * compose.density.density))
        }
        val duringDrag = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        assertTrue("drag continues after immediate selection", abs(duringDrag.top - exposed.top) > 2f || abs(duringDrag.height - exposed.height) > 2f)
        compose.onNodeWithTag("wheel").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1000)
        assertEquals("drag advances from the immediately selected card", "wheel-2", selectedCardTag())
        val settled = tag("wheel-2").fetchSemanticsNode().boundsInRoot
        assertEquals("selected card settles horizontal", settled.height.toDouble(), settled.width.toDouble() / BankCardAspectRatio, 2.0)
    }

    @Test fun tappingAnExposedCardBringsItToTheForeground() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        compose.mainClock.advanceTimeBy(1000)
        val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        val exposed = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        val centers = copyBounds()
        assertTrue("previous card is above the active card", centers.getValue(-1).y < centers.getValue(0).y)
        assertTrue("next card is below the active card", centers.getValue(1).y > centers.getValue(0).y)
        val tip = exposedTip(exposed, active, -10f)
        compose.onNodeWithTag("wheel").performTouchInput {
            click(tip)
        }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 2 张，共 8 张；上下滑动旋转")
        )
        val settled = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        assertEquals("selected blade returns to horizontal", settled.height.toDouble(), settled.width.toDouble() / BankCardAspectRatio, 2.0)
    }
    @Test fun tappingWrappedCardAnimatesTheShortWayAndSettlesHorizontal() {
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        val wrapped = tag("wheel-7").fetchSemanticsNode().boundsInRoot
        val tip = exposedTip(wrapped, active, 10f)
        compose.onNodeWithTag("wheel").performTouchInput {
            click(tip)
        }
        compose.mainClock.advanceTimeBy(100)
        val mid = tag("wheel-7").fetchSemanticsNode().boundsInRoot
        assertTrue("selection has an intermediate rotation", abs(mid.height - wrapped.height) > 2f || abs(mid.top - wrapped.top) > 2f)

        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
        val settled = tag("wheel-7").fetchSemanticsNode().boundsInRoot
        assertEquals("wrapped target settles horizontal", settled.height.toDouble(), settled.width.toDouble() / BankCardAspectRatio, 2.0)
    }
    @Test fun activeCardStaysTopmostAndClickableThroughoutCircularMotion() {
        val opened = mutableListOf<String>()
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = { opened += it.entry.id }, content = content()) } }
        compose.mainClock.advanceTimeBy(1000)
        tag("wheel-0").performClick()
        compose.runOnIdle { assertEquals(listOf("wheel-0"), opened) }

        val wheel = compose.onNodeWithTag("wheel")
        fun clickCurrentActive(): String {
            val state = accessibilityWheel().fetchSemanticsNode().config[SemanticsProperties.StateDescription]
            val index = checkNotNull(Regex("""第 (\d+) 张，共 \d+ 张""").find(state)).groupValues[1].toInt() - 1
            val id = "wheel-$index"
            val center = tag(id).fetchSemanticsNode().boundsInRoot.center
            wheel.performTouchInput { click(center) }
            return id
        }
        wheel.performTouchInput { swipe(center, center + Offset(0f, -100f), durationMillis = 180) }
        compose.mainClock.advanceTimeBy(1000)
        val activeId = clickCurrentActive()
        compose.runOnIdle { assertEquals(listOf("wheel-0", activeId), opened) }
        compose.mainClock.advanceTimeBy(1000)
        val nextActiveId = clickCurrentActive()
        compose.runOnIdle { assertEquals(listOf("wheel-0", activeId, nextActiveId), opened) }
    }

    @Test fun activeCardRemainsTopmostDuringSelectionAnimation() {
        val opened = mutableListOf<String>()
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = { opened += it.entry.id }, content = content()) } }
        compose.mainClock.advanceTimeBy(1000)
        val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        val exposed = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        val tip = exposedTip(exposed, active, -10f)
        compose.onNodeWithTag("wheel").performTouchInput {
            click(tip)
        }
        compose.mainClock.advanceTimeBy(80)
        val activeDuringSelection = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        val neighbor = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        assertTrue("non-active blade overlaps active center", neighbor.contains(activeDuringSelection.center))
        val selectedDuringAnimation = selectedCardTag()
        tag(selectedDuringAnimation).assertExists()
        compose.mainClock.advanceTimeBy(1000)
        val settled = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        assertEquals("selected blade settles horizontal", settled.height.toDouble(), settled.width.toDouble() / BankCardAspectRatio, 2.0)
        assertEquals("wheel-1", selectedCardTag())
        compose.onNodeWithTag("wheel").performTouchInput { click(settled.center) }
        compose.runOnIdle { assertEquals(listOf("wheel-1"), opened) }
    }

    @Test fun draggingChangesAnglesAndSettlesOnAnExistingCard() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        val wheel = compose.onNodeWithTag("wheel")
        val idle = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        wheel.performTouchInput {
            down(center)
            moveBy(Offset(0f, 100f))
        }
        val dragged = tag("wheel-1").fetchSemanticsNode().boundsInRoot
        assertTrue("drag rotates the blade", abs(dragged.top - idle.top) > 2f || abs(dragged.height - idle.height) > 2f)
        wheel.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
        val settled = tag("wheel-7").fetchSemanticsNode().boundsInRoot
        assertEquals("settled active blade is horizontal", settled.height.toDouble(), settled.width.toDouble() / BankCardAspectRatio, 2.0)
    }

    @Test fun customActionsWrapPastBothEndsWithoutChangingCardOrder() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        fun action(label: String) {
            val action = accessibilityWheel().fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == label }
            compose.runOnIdle { action.action() }
            compose.mainClock.advanceTimeBy(1000)
        }
        action("上一张卡片")
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
        action("下一张卡片")
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 1 张，共 8 张；上下滑动旋转")
        )
        repeat(7) { action("下一张卡片") }
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
        compose.runOnIdle { assertEquals((0 until 8).map { "wheel-$it" }, cards.map { it.entry.id }) }
    }

    @Test fun swipeRotatesTheFanAndTapOpensTheForegroundCard() {
        val cards = cards()
        val opened = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                WalletWheel(cards, Modifier.testTag("wheel"), onOpen = { opened += it.entry.id }, content = content())
            }
        }
        val wheel = compose.onNodeWithTag("wheel")
        wheel.performTouchInput { swipe(center, center + Offset(0f, 100f), durationMillis = 180) }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
        tag("wheel-7").performClick()
        compose.runOnIdle { assertEquals(listOf("wheel-7"), opened) }
    }

    @Test fun accessibilityScrollAndCustomActionsRotateWithoutChangingOrder() {
        val cards = cards()
        compose.setContent { MaterialTheme { WalletWheel(cards, Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        val wheel = accessibilityWheel()
        val next = wheel.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "下一张卡片" }
        compose.runOnIdle { next.action() }
        compose.mainClock.advanceTimeBy(1000)
        wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 2 张，共 8 张；上下滑动旋转"))
        val scroll = wheel.fetchSemanticsNode().config[SemanticsActions.ScrollBy]
        compose.runOnIdle { scroll.action!!.invoke(0f, 56f * compose.density.density) }
        compose.mainClock.advanceTimeBy(1000)
        wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 3 张，共 8 张；上下滑动旋转"))
        compose.runOnIdle { assertEquals((0 until 8).map { "wheel-$it" }, cards.map { it.entry.id }) }
    }

    @Test fun accessibilityNextAndPreviousWrapAcrossBothEnds() {
        compose.setContent { MaterialTheme { WalletWheel(cards(), Modifier.testTag("wheel"), onOpen = {}, content = content()) } }
        val wheel = accessibilityWheel()
        val previous = wheel.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "上一张卡片" }
        compose.runOnIdle { previous.action() }
        compose.mainClock.advanceTimeBy(1000)
        wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转"))
        val next = wheel.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "下一张卡片" }
        compose.runOnIdle { next.action() }
        compose.mainClock.advanceTimeBy(1000)
        wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 1 张，共 8 张；上下滑动旋转"))
    }

    @Test fun denseWheelKeepsNineteenCopiesAndReadableActiveCenterWhileOuterCardsCrop() {
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                MaterialTheme {
                    WalletWheel(cards(), Modifier.testTag("wheel").fillMaxWidth(0.5f).fillMaxHeight(0.25f), onOpen = {}, content = content())
                }
            }
        }
        compose.waitForIdle()
        val root = compose.onNodeWithTag("wheel").fetchSemanticsNode().boundsInRoot
        assertEquals(19, copyBounds().size)
        val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        assertTrue("active center is readable", active.center.x in root.left..root.right && active.center.y in root.top..root.bottom)
        assertTrue("active right edge is on screen", active.right <= root.right + 2f)
        val rendered = compose.onRoot().captureToImage().asAndroidBitmap()
        val red = Color(0xFFE5484D).toArgb()
        save(rendered, "dense-crop-root.png")
        val rightEdgeRed = (root.top.toInt() until root.bottom.toInt()).any { y -> colorDistance(rendered.getPixel(root.right.toInt() - 1, y), red) < 40f }
        assertTrue("outer card pixels still reach the cropped side", rightEdgeRed)
        for (y in listOf(root.top.toInt(), root.bottom.toInt() - 1)) {
            assertTrue("no card face touches horizontal edge y=$y", (root.left.toInt() until root.right.toInt()).none { x ->
                colorDistance(rendered.getPixel(x, y), red) < 40f
            })
        }
        assertInteractiveCards(8)
    }

    @Test fun framesRenderIdleMidDragAndSettledPinwheels() {
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                MaterialTheme { WalletWheel(cards(8), Modifier.testTag("wheel"), onOpen = {}, content = content()) }
            }
        }
        val wheel = compose.onNodeWithTag("wheel")
        val idle = wheel.captureToImage().asAndroidBitmap()
        save(idle, "pinwheel-idle.png")
        val active = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        val blue = Color(0xFF2F6FED).toArgb()
        assertTrue("active card renders its own color", colorDistance(idle.getPixel(active.center.x.toInt(), active.center.y.toInt()), blue) < 40f)

        wheel.performTouchInput {
            down(center)
            moveBy(Offset(0f, 100f))
        }
        val midDrag = wheel.captureToImage().asAndroidBitmap()
        save(midDrag, "pinwheel-mid-drag.png")
        assertTrue("drag changes the rendered fan", !idle.sameAs(midDrag))
        wheel.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1000)

        assertEquals(19, copyBounds().size)
        assertInteractiveCards(8)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 8 张，共 8 张；上下滑动旋转")
        )
        val settled = wheel.captureToImage().asAndroidBitmap()
        save(settled, "pinwheel-settled.png")
        assertTrue("settled fan differs from idle", !idle.sameAs(settled))
        assertTrue("settled fan differs from mid-drag", !midDrag.sameAs(settled))
        val settledActive = tag("wheel-7").fetchSemanticsNode().boundsInRoot
        assertEquals("settled active blade is horizontal", settledActive.height.toDouble(), settledActive.width.toDouble() / BankCardAspectRatio, 2.0)
        val next = accessibilityWheel().fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "下一张卡片" }
        compose.runOnIdle { next.action() }
        compose.mainClock.advanceTimeBy(1000)
        accessibilityWheel().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第 1 张，共 8 张；上下滑动旋转")
        )
        val wrapped = wheel.captureToImage().asAndroidBitmap()
        save(wrapped, "pinwheel-wrap.png")
        assertTrue("wrapped fan differs from settled fan", !settled.sameAs(wrapped))
        val wrappedActive = tag("wheel-0").fetchSemanticsNode().boundsInRoot
        assertEquals("wrapped active blade is horizontal", wrappedActive.height.toDouble(), wrappedActive.width.toDouble() / BankCardAspectRatio, 2.0)
    }

    private fun save(bitmap: Bitmap, name: String) {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        File(cache, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun colorDistance(expected: Int, actual: Int): Float {
        var squared = 0.0
        for (channel in 0..2) {
            val shift = 16 - channel * 8
            val delta = abs(((expected shr shift) and 0xFF) - ((actual shr shift) and 0xFF)).toDouble()
            squared += delta * delta
        }
        return kotlin.math.sqrt(squared).toFloat()
    }
}
