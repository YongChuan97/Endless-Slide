package com.example.ui

import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.GameState
import com.example.game.GameViewModel
import com.example.game.ObstacleType
import com.example.ui.theme.CreamyWhite
import com.example.ui.theme.MutedGray
import com.example.ui.theme.PureBlack
import com.example.ui.theme.TransparentBlack
import kotlin.math.max

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GameScreen(viewModel: GameViewModel) {
  val gameState by viewModel.gameState
  val score by viewModel.score
  val bestScore by viewModel.bestScore
  val isMuted by viewModel.isMuted
  val deathFlashAlpha by viewModel.deathFlashAlpha

  // Game Loop Tick integration using compose frame timing
  LaunchedEffect(gameState) {
    var lastTime = System.currentTimeMillis()
    if (gameState == GameState.PLAYING || gameState == GameState.DYING) {
      while (true) {
        withFrameMillis { frameTime ->
          val now = System.currentTimeMillis()
          val elapsedSec = ((now - lastTime) / 1000f).coerceIn(0f, 0.05f)
          lastTime = now
          viewModel.tickGame(elapsedSec)
        }
      }
    } else {
      // In menus, keep ticking particle emitters & visuals at moderate pace
      while (true) {
        withFrameMillis { frameTime ->
          val now = System.currentTimeMillis()
          val elapsedSec = ((now - lastTime) / 1000f).coerceIn(0f, 0.05f)
          lastTime = now
          viewModel.tickGame(elapsedSec)
        }
      }
    }
  }

  val isPowerUpActive by viewModel.isPowerUpActive
  val bgSolidColor = if (isPowerUpActive) Color(0xFF0D0E15) else CreamyWhite

  // Pointer input triggers and gestures for extensible holds
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(bgSolidColor)
      .pointerInteropFilter { motionEvent ->
        when (motionEvent.action) {
          MotionEvent.ACTION_DOWN -> {
            viewModel.onPointerDown()
            true
          }
          MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            viewModel.onPointerUp()
            true
          }
          else -> false
        }
      }
  ) {

    // 1. Core Physics Canvas drawing layer
    Canvas(
      modifier = Modifier
        .fillMaxSize()
        .testTag("game_canvas")
    ) {
      // Fix coordinate space: keep vertical space constant at 1380 world units to zoom out more
      val virtualHeight = 1380f
      val scale = size.height / virtualHeight
      val virtualWidth = size.width / scale

      val camX = viewModel.cameraX.value
      val camY = viewModel.cameraY.value

      // Projection mapping from world (x,y) to Canvas pixels
      fun toScreenX(worldX: Float) = (worldX - camX) * scale
      fun toScreenY(worldY: Float) = size.height - (worldY - camY) * scale
      fun toScreenSize(size: Float) = size * scale

      if (isPowerUpActive) {
        // Draw meteor shower background
        val timeMs = System.currentTimeMillis()
        val meteorColor1 = Color(0xFFFFD700) // Gold
        val meteorColor2 = Color(0xFF60A5FA) // Ice Blue
        for (m in 0 until 8) {
          val progress = ((timeMs + m * 719321) % 2500) / 2500f
          val startX = (m * 0.25f) * size.width + size.width * 0.08f
          val startY = -60f
          
          val mx = startX - progress * (size.width * 0.58f)
          val my = startY + progress * (size.height * 0.78f)
          
          // Draw diagonal sparkling line
          drawLine(
            brush = androidx.compose.ui.graphics.Brush.linearGradient(
              colors = listOf(Color.Transparent, meteorColor2.copy(alpha = 0.42f), meteorColor1.copy(alpha = 0.88f), Color.White),
              start = Offset(mx + 90f, my - 60f),
              end = Offset(mx, my)
            ),
            start = Offset(mx + 90f, my - 60f),
            end = Offset(mx, my),
            strokeWidth = toScreenSize(3.5f)
          )
          // Shimmer head
          drawCircle(
            color = Color.White,
            radius = toScreenSize(3f),
            center = Offset(mx, my)
          )
          drawCircle(
            color = meteorColor1.copy(alpha = 0.35f),
            radius = toScreenSize(8f),
            center = Offset(mx, my)
          )
        }
      } else {
        // Draw background parallax clouds so the player knows they are moving
        val cloudColor = PureBlack.copy(alpha = 0.05f)
        val cloudSpacing = 420f
        val startCloudIdx = (camX * 0.4f / cloudSpacing).toInt() - 2
        val endCloudIdx = ((camX * 0.4f + virtualWidth) / cloudSpacing).toInt() + 2

        for (i in startCloudIdx..endCloudIdx) {
          val seedShift = (i * 1234567)
          val cloudX = i * cloudSpacing + (Math.abs(seedShift % 180))
          val cloudY = 550f + (Math.abs(seedShift % 220))
          val cloudW = 160f + (Math.abs(seedShift % 100))
          val cloudH = 50f + (Math.abs(seedShift % 30))

          val screenCloudX = toScreenX(cloudX + camX * 0.6f) // 0.6f parallax factor
          val screenCloudY = toScreenY(cloudY)
          val drawCloudW = toScreenSize(cloudW)
          val drawCloudH = toScreenSize(cloudH)
          val cornerRadius = drawCloudH / 2f

          drawRoundRect(
            color = cloudColor,
            topLeft = Offset(screenCloudX, screenCloudY),
            size = Size(drawCloudW, drawCloudH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadius, cornerRadius)
          )
        }
      }

      // Draw all platforms using dynamic time-based positions
      val currentTime = System.currentTimeMillis()
      val drawColor = if (isPowerUpActive) Color.White else PureBlack
      viewModel.platforms.forEach { platform ->
        val dynamicX1 = platform.getDynamicX1(currentTime)
        val dynamicX2 = platform.getDynamicX2(currentTime)
        val x1 = toScreenX(dynamicX1)
        val x2 = toScreenX(dynamicX2)
        val py = toScreenY(platform.y)
        val h = toScreenSize(16f) // Thin rectangle platforms

        if (platform.isSlider) {
          // Premium high-tech look for sliding platform
          // Core sleek brutalist base
          drawRect(
            color = drawColor,
            topLeft = Offset(x1, py),
            size = Size(x2 - x1, h)
          )
          // Glowing top edge (beautiful blue stripe)
          drawRect(
            color = if (isPowerUpActive) Color.White else Color(0xFF60A5FA),
            topLeft = Offset(x1, py),
            size = Size(x2 - x1, toScreenSize(4f))
          )
          // Futuristic sliding bumper cores on sides
          val bumperColor = if (isPowerUpActive) Color.White else Color(0xFF2563EB)
          drawRect(
            color = bumperColor,
            topLeft = Offset(x1, py),
            size = Size(toScreenSize(12f), h)
          )
          drawRect(
            color = bumperColor,
            topLeft = Offset(x2 - toScreenSize(12f), py),
            size = Size(toScreenSize(12f), h)
          )
        } else {
          // Standard classic premium platform
          drawRect(
            color = drawColor,
            topLeft = Offset(x1, py),
            size = Size(x2 - x1, h)
          )
        }
      }

      // Draw collectible stars in the game
      viewModel.stars.forEach { star ->
        if (!star.isCollected) {
          val sx = toScreenX(star.x)
          val sy = toScreenY(star.y)
          val sizeValue = toScreenSize(36f) // solid star width

          // Create standard 5-point star path
          val starPath = Path()
          val outerRadius = sizeValue / 2f
          val innerRadius = outerRadius * 0.45f
          val points = 5
          val angleStep = Math.PI / points
          
          for (j in 0 until (points * 2)) {
            val r = if (j % 2 == 0) outerRadius else innerRadius
            val angle = j * angleStep - Math.PI / 2
            val pX = sx + r * Math.cos(angle).toFloat()
            val pY = sy + r * Math.sin(angle).toFloat()
            if (j == 0) {
              starPath.moveTo(pX, pY)
            } else {
              starPath.lineTo(pX, pY)
            }
          }
          starPath.close()

          // Draw neon golden glow factor
          drawCircle(
            color = Color(0xFFFFD700).copy(alpha = 0.35f),
            radius = outerRadius * 1.6f,
            center = Offset(sx, sy)
          )

          // Fill standard gold shape
          drawPath(path = starPath, color = Color(0xFFFFD700))
          
          // Outer white high-contrast shell
          drawPath(
            path = starPath,
            color = Color.White,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = toScreenSize(1.5f))
          )
        }
      }

      // Draw obstacles
      viewModel.obstacles.forEach { obs ->
        val ox1 = toScreenX(obs.x1)
        val ox2 = toScreenX(obs.x2)
        val oy = toScreenY(obs.y)
        val ohHeight = toScreenSize(obs.height)
        val obstacleColor = if (isPowerUpActive) Color.White else PureBlack

        when (obs.type) {
          ObstacleType.SPIKE -> {
            // Draw upward pointing spike triangle
            val path = Path().apply {
              moveTo((ox1 + ox2) / 2f, oy - ohHeight)
              lineTo(ox1, oy)
              lineTo(ox2, oy)
              close()
            }
            drawPath(path = path, color = obstacleColor)
          }
          ObstacleType.STEAM_VENT -> {
            // Draw a elegant steam vent design
            val ventWidth = ox2 - ox1
            val ventHeight = ohHeight
            
            // 1. Draw a clean trapezoidal metal vent casing
            val path = Path().apply {
              moveTo(ox1 + ventWidth * 0.15f, oy - ventHeight)
              lineTo(ox2 - ventWidth * 0.15f, oy - ventHeight)
              lineTo(ox2, oy)
              lineTo(ox1, oy)
              close()
            }
            drawPath(path = path, color = obstacleColor)

            // 2. Draw active glowing steam slit
            drawLine(
              color = if (isPowerUpActive) Color(0xFF0D0E15) else CreamyWhite,
              start = Offset(ox1 + ventWidth * 0.25f, oy - ventHeight + toScreenSize(1.5f)),
              end = Offset(ox2 - ventWidth * 0.25f, oy - ventHeight + toScreenSize(1.5f)),
              strokeWidth = toScreenSize(2f)
            )

            // 3. Draw dynamic steam puffs rising upwards
            val animationTime = System.currentTimeMillis()
            val steamPuffCount = 4
            val maxSteamHeight = toScreenSize(250f)
            
            for (j in 0 until steamPuffCount) {
              val offsetProgress = (j.toFloat() / steamPuffCount.toFloat())
              val progress = ((animationTime / 1500f) + offsetProgress) % 1.0f
              
              // Steam rises: vertical Y position decreases
              val steamY = (oy - ventHeight) - progress * maxSteamHeight
              
              // Soft horizontal wobbly swing using sine wave
              val waveAngle = progress * 2f * Math.PI.toFloat() + (j * 1.5f)
              val wobble = Math.sin(waveAngle.toDouble()).toFloat() * toScreenSize(12f)
              val steamX = (ox1 + ox2) / 2f + wobble
              
              val steamRadius = toScreenSize(12f + progress * 22f)
              val steamAlpha = (1f - progress) * 0.16f
              
              drawCircle(
                color = obstacleColor.copy(alpha = steamAlpha),
                radius = steamRadius,
                center = Offset(steamX, steamY)
              )
              
              // Inner light highlights for a layered fluffy visual look
              drawCircle(
                color = obstacleColor.copy(alpha = steamAlpha * 0.45f),
                radius = steamRadius * 0.55f,
                center = Offset(steamX - steamRadius * 0.12f, steamY - steamRadius * 0.12f)
              )
            }
          }
        }
      }

      // Draw jump particles trailing & landing dusts
      viewModel.particles.forEach { part ->
        val px = toScreenX(part.x)
        val py = toScreenY(part.y)
        val pSize = toScreenSize(part.size)

        if (part.isStar) {
          // Draw actual 5-pointed star particle!
          val starPath = Path()
          val outerRadius = pSize / 2f
          val innerRadius = outerRadius * 0.4f
          val points = 5
          val angleStep = Math.PI / points
          
          for (j in 0 until (points * 2)) {
            val r = if (j % 2 == 0) outerRadius else innerRadius
            val angle = j * angleStep - Math.PI / 2
            val sx = px + r * Math.cos(angle).toFloat()
            val sy = py + r * Math.sin(angle).toFloat()
            if (j == 0) {
              starPath.moveTo(sx, sy)
            } else {
              starPath.lineTo(sx, sy)
            }
          }
          starPath.close()
          drawPath(path = starPath, color = part.color.copy(alpha = part.alpha))
        } else {
          // Normal particle square
          drawRect(
            color = part.color.copy(alpha = part.alpha),
            topLeft = Offset(px - pSize / 2, py - pSize / 2),
            size = Size(pSize, pSize)
          )
        }
      }

      // Draw the Player square applying custom bottom-anchored squash-stretch if alive
      if (gameState != GameState.DYING && gameState != GameState.GAME_OVER) {
        val pX = viewModel.playerX.value
        val pY = viewModel.playerY.value
        val sqY = viewModel.squashY.value
        val stY = viewModel.stretchY.value

        // Squash/Stretch mappings
        val baseW = viewModel.playerWidth
        val baseH = viewModel.playerHeight

        // Horizontal scales expand as vertical scales squash to retain volume
        val runW = baseW * (2f - sqY) * (2f - stY / 1.15f)
        val runH = baseH * sqY * stY

        val drawW = toScreenSize(runW)
        val drawH = toScreenSize(runH)

        // Subtract from the bottom base position to keep it anchored on floor
        val screenPx = toScreenX(pX + baseW / 2f) - drawW / 2f
        val screenPy = toScreenY(pY) - drawH

        val isFlashingPlayer by viewModel.isFlashingPlayer
        val playerColor = if (isFlashingPlayer) {
          Color.White
        } else if (isPowerUpActive) {
          val animTime = System.currentTimeMillis()
          val cycleColors = listOf(
            Color(0xFFFF3333),
            Color(0xFFFF9933),
            Color(0xFFFFE633),
            Color(0xFF33FF33),
            Color(0xFF3333FF),
            Color(0xFFB333FF)
          )
          val idx = ((animTime / 150) % cycleColors.size).toInt()
          cycleColors[idx]
        } else {
          Color(0xFF1A1A1A)
        }

        drawRoundRect(
          color = playerColor,
          topLeft = Offset(screenPx, screenPy),
          size = Size(drawW, drawH),
          cornerRadius = androidx.compose.ui.geometry.CornerRadius(toScreenSize(10f), toScreenSize(10f))
        )
      }
    }

    // 2. Full-Screen Brief White Flash on Death
    if (deathFlashAlpha > 0f) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.White.copy(alpha = deathFlashAlpha))
      )
    }

    // 3. Play HUD (Current meter score, volume toggle)
    if (gameState == GameState.PLAYING) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 48.dp, start = 24.dp, end = 24.dp)
      ) {
        // Mute toggle top left
        val muteBgColor = if (isPowerUpActive) CreamyWhite else PureBlack
        val muteIconColor = if (isPowerUpActive) PureBlack else CreamyWhite

        Box(
          modifier = Modifier
            .size(48.dp)
            .background(muteBgColor, shape = RoundedCornerShape(0.dp))
            .clickable { viewModel.toggleMute() }
            .testTag("mute_toggle_button")
            .align(Alignment.CenterStart),
          contentAlignment = Alignment.Center
        ) {
          Canvas(modifier = Modifier.size(20.dp)) {
            val strokeWidth = 1.8f.dp.toPx()
            // Draw left note head
            drawCircle(
              color = muteIconColor,
              radius = 2.8f.dp.toPx(),
              center = Offset(5.5f.dp.toPx(), 14.5f.dp.toPx())
            )
            // Draw right note head
            drawCircle(
              color = muteIconColor,
              radius = 2.8f.dp.toPx(),
              center = Offset(13.5f.dp.toPx(), 11.5f.dp.toPx())
            )

            // Left stem
            drawLine(
              color = muteIconColor,
              start = Offset(8f.dp.toPx(), 14.5f.dp.toPx()),
              end = Offset(8f.dp.toPx(), 4f.dp.toPx()),
              strokeWidth = strokeWidth
            )

            // Right stem
            drawLine(
              color = muteIconColor,
              start = Offset(16f.dp.toPx(), 11.5f.dp.toPx()),
              end = Offset(16f.dp.toPx(), 1f.dp.toPx()),
              strokeWidth = strokeWidth
            )

            // Top beam 1 (Double beam for sixteenth notes)
            drawLine(
              color = muteIconColor,
              start = Offset(8f.dp.toPx(), 4f.dp.toPx()),
              end = Offset(16f.dp.toPx(), 1f.dp.toPx()),
              strokeWidth = strokeWidth + 0.8f.dp.toPx()
            )

            // Top beam 2
            drawLine(
              color = muteIconColor,
              start = Offset(8f.dp.toPx(), 7.5f.dp.toPx()),
              end = Offset(16f.dp.toPx(), 4.5f.dp.toPx()),
              strokeWidth = strokeWidth + 0.8f.dp.toPx()
            )

            // If muted, draw a distinct low-contrast diagonal bar
            if (isMuted) {
              drawLine(
                color = MutedGray,
                start = Offset(1.5f.dp.toPx(), 18.5f.dp.toPx()),
                end = Offset(18.5f.dp.toPx(), 1.5f.dp.toPx()),
                strokeWidth = strokeWidth + 0.5f.dp.toPx()
              )
            }
          }
        }

        // Top Middle Best Score Display
        Text(
          text = "BEST ${bestScore}m",
          fontSize = 17.sp,
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.Bold,
          color = if (isPowerUpActive) CreamyWhite else PureBlack,
          modifier = Modifier
            .align(Alignment.Center)
            .testTag("hi_score_middle_display")
        )

        // Distance meter & Star UI collection top right
        Column(
          horizontalAlignment = Alignment.End,
          modifier = Modifier.align(Alignment.CenterEnd)
        ) {
          Text(
            text = "${score}m",
            fontSize = 32.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            color = if (isPowerUpActive) CreamyWhite else PureBlack,
            modifier = Modifier.testTag("score_multiplier_display")
          )

          Spacer(modifier = Modifier.height(4.dp))

          // Star shelf UI collection
          Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.testTag("star_collection_shelf")
          ) {
            val collectedStarsCount by viewModel.collectedStars
            if (isPowerUpActive) {
              val timeLeft = viewModel.powerUpTimeRemaining.value
              Text(
                text = "⚡ BOOST ${String.format("%.1f", timeLeft)}s",
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFD700)
              )
            } else {
              repeat(3) { index ->
                val isFilled = index < collectedStarsCount
                Text(
                  text = if (isFilled) "★" else "☆",
                  fontSize = 22.sp,
                  fontWeight = FontWeight.Bold,
                  color = if (isFilled) Color(0xFFFFD700) else (if (isPowerUpActive) Color.DarkGray else Color.LightGray)
                )
              }
            }
          }
        }
      }
    }

    // 4. Overlays - Start Screen Menu
    if (gameState == GameState.START) {
      // Simple brutalist start screen Overlay
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Spacer(modifier = Modifier.weight(1.2f))

        // Large Game Title
        Text(
          text = "ENDLESS\nSLIDE",
          style = MaterialTheme.typography.displayLarge.copy(
            fontSize = 58.sp,
            lineHeight = 56.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-1.5).sp
          ),
          color = PureBlack,
          textAlign = TextAlign.Center,
          modifier = Modifier.testTag("start_screen_title")
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Best Score text block
        Text(
          text = "HI-SCORE: ${bestScore}m",
          fontSize = 18.sp,
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.Bold,
          color = PureBlack,
          modifier = Modifier.testTag("best_score_label")
        )

        Spacer(modifier = Modifier.weight(1f))

        // Animated "PLAY GAME" prompt
        val buttonAnim = remember { Animatable(0.4f) }
        LaunchedEffect(Unit) {
          buttonAnim.animateTo(
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
              animation = tween(1000, easing = LinearEasing),
              repeatMode = RepeatMode.Reverse
            )
          )
        }

        Box(
          modifier = Modifier
            .fillMaxWidth(0.8f)
            .background(PureBlack, shape = RoundedCornerShape(0.dp))
            .padding(vertical = 18.dp)
            .clickable { viewModel.onPointerDown() }
            .testTag("start_prompt_button"),
          contentAlignment = Alignment.Center
        ) {
          Text(
            text = "TAP TO SLIDE",
            fontSize = 20.sp,
            fontWeight = FontWeight.Black,
            color = CreamyWhite,
            letterSpacing = 2.sp
          )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Help guides
        Text(
          text = "TAP: JUMP   |   HOLD: EXTEND FLIGHT",
          fontSize = 12.sp,
          fontFamily = FontFamily.Monospace,
          color = PureBlack.copy(alpha = 0.6f)
        )

        Spacer(modifier = Modifier.weight(0.4f))

        // Credits label
        Text(
          text = "credits: YongBoi",
          fontSize = 11.sp,
          fontFamily = FontFamily.Monospace,
          color = PureBlack.copy(alpha = 0.45f),
          modifier = Modifier
            .padding(bottom = 56.dp)
            .testTag("yongboi_credits_label")
        )
      }
    }

    // 5. Overlays - Game Over Screen Menu
    if (gameState == GameState.GAME_OVER) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(TransparentBlack)
          .padding(24.dp),
        contentAlignment = Alignment.Center
      ) {
        // Brutalist Card Center with no border curves/curves, raw outlines
        Column(
          modifier = Modifier
            .fillMaxWidth(0.92f)
            .background(CreamyWhite)
            .border(4.dp, PureBlack)
            .padding(28.dp),
          horizontalAlignment = Alignment.CenterHorizontally
        ) {
          Text(
            text = "GAME OVER",
            fontSize = 44.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-1).sp,
            color = PureBlack,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("game_over_header")
          )

          Spacer(modifier = Modifier.height(24.dp))

          // Score panel
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text(
              text = "REACHED:",
              fontSize = 16.sp,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.Bold,
              color = PureBlack
            )
            Text(
              text = "${score}m",
              fontSize = 18.sp,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.Black,
              color = PureBlack,
              modifier = Modifier.testTag("reached_score_label")
            )
          }

          Spacer(modifier = Modifier.height(8.dp))

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text(
              text = "BEST DISTANCE:",
              fontSize = 16.sp,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.Bold,
              color = PureBlack
            )
            Text(
              text = "${bestScore}m",
              fontSize = 18.sp,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.Black,
              color = PureBlack,
              modifier = Modifier.testTag("best_distance_over_label")
            )
          }

          Spacer(modifier = Modifier.height(36.dp))

          // Bold solid Restart Start play button
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .background(PureBlack)
              .clickable { viewModel.resetGame() }
              .padding(vertical = 16.dp)
              .testTag("restart_button"),
            contentAlignment = Alignment.Center
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.Center
            ) {
              Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Restart",
                tint = CreamyWhite,
                modifier = Modifier.size(24.dp)
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = "SLIDE AGAIN",
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                color = CreamyWhite,
                letterSpacing = 1.sp
              )
            }
          }
        }
      }
    }
  }
}
