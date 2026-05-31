package com.example.game

import android.app.Application
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioSynthesizer
import com.example.data.AppDatabase
import com.example.data.GameRepository
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

enum class GameState {
  START,
  PLAYING,
  DYING,
  GAME_OVER
}

enum class ObstacleType {
  SPIKE,
  STEAM_VENT
}

data class Platform(
  val id: Int,
  val x1: Float,
  val x2: Float,
  val y: Float,
  val isSlider: Boolean = false,
  val slideRange: Float = 0f,
  val slideSpeed: Float = 0f,
  val initialX1: Float = x1
) {
  fun getDynamicX1(elapsedTimeMs: Long): Float {
    if (!isSlider || slideSpeed <= 0f || slideRange <= 0f) return x1
    val period = (2f * slideRange) / slideSpeed
    val timeSec = (elapsedTimeMs / 1000f) % period
    val halfPeriod = period / 2f
    val offset = if (timeSec < halfPeriod) {
      (timeSec / halfPeriod) * slideRange
    } else {
      ((period - timeSec) / halfPeriod) * slideRange
    }
    return initialX1 + offset
  }

  fun getDynamicX2(elapsedTimeMs: Long): Float {
    val width = x2 - x1
    return getDynamicX1(elapsedTimeMs) + width
  }
}

data class Obstacle(
  val id: Int,
  val type: ObstacleType,
  val x1: Float,
  val x2: Float,
  val y: Float, // base height
  val height: Float
)

data class Star(
  val id: Int,
  val x: Float,
  val y: Float,
  var isCollected: Boolean = false
)

data class Particle(
  var x: Float,
  var y: Float,
  var vx: Float,
  var vy: Float,
  var size: Float,
  var alpha: Float,
  val maxLife: Float,
  var currentLife: Float,
  val color: Color = Color(0xFF1D1B20),
  val isStar: Boolean = false
)

class GameViewModel(application: Application) : AndroidViewModel(application) {

  private val repository: GameRepository
  val audioSynthesizer = AudioSynthesizer()

  // Game States
  var databaseLoaded = mutableStateOf(false)
  var gameState = mutableStateOf(GameState.START)
  var score = mutableStateOf(0)
  var bestScore = mutableStateOf(0)
  var isMuted = mutableStateOf(false)
  var deathFlashAlpha = mutableStateOf(0f)
  private var deathTimer = 0f
  private val deathDelay = 0.65f

  // Player state
  var playerX = mutableStateOf(100f)
  var playerY = mutableStateOf(300f)
  var playerVy = mutableStateOf(0f)
  var isJumping = mutableStateOf(false)
  var jumpsRemaining = mutableStateOf(2)
  var squashY = mutableStateOf(1f)
  var stretchY = mutableStateOf(1f)

  // Input states
  private var isHoldingJump = false
  private var jumpHoldTime = 0f
  private val maxJumpHoldDuration = 0.35f // seconds

  // Coyote jump states
  private var coyoteTimeTimer = 0f
  private val maxCoyoteTime = 0.18f // generous 180ms window
  private var wasLaunchedBySteam = false

  // Lists of assets
  val platforms = mutableStateListOf<Platform>()
  val obstacles = mutableStateListOf<Obstacle>()
  val particles = CopyOnWriteArrayList<Particle>()
  val stars = mutableStateListOf<Star>()

  // Power-up states
  val collectedStars = mutableStateOf(0)
  val isPowerUpActive = mutableStateOf(false)
  val powerUpTimeRemaining = mutableStateOf(0f)
  val isMicroPaused = mutableStateOf(false)
  val microPauseTimer = mutableStateOf(0f)
  val isFlashingPlayer = mutableStateOf(false)

  // Camera coordinates (smoothing)
  var cameraX = mutableStateOf(0f)
  var cameraY = mutableStateOf(0f)

  // Generator tracking
  private var nextPlatformId = 0
  private var nextObstacleId = 0
  private var nextStarId = 0
  private var lastPlatformMaxX = 0f
  private var lastPlatformY = 250f
  private var lastSliderSpawnX = 10000f
  private var lastStarSpawnX = 0f
  private var nextStarSpawnMinX = 10000f

  // Constants
  val playerWidth = 46f
  val playerHeight = 46f
  private val playerSpeedX = 540f // faster automatic sliding
  private val jumpVelocity = 760f // boosted jump impulse to clear larger gaps at higher speed
  private val gravity = -2000f // slightly stronger responsive descent gravity
  private val glideGravity = -720f // adjusted responsive glide gravity

  init {
    val database = AppDatabase.getDatabase(application)
    repository = GameRepository(database.highScoreDao())

    // Load High Score from Room
    viewModelScope.launch {
      repository.highScore.collectLatest { score ->
        bestScore.value = score
        databaseLoaded.value = true
      }
    }

    resetGame()
  }

  fun toggleMute() {
    isMuted.value = !isMuted.value
    audioSynthesizer.isMuted = isMuted.value
  }

  fun onPointerDown() {
    when (gameState.value) {
      GameState.START -> {
        startGameRun()
      }
      GameState.PLAYING -> {
        if (jumpsRemaining.value > 0) {
          playerVy.value = jumpVelocity
          isJumping.value = true
          isHoldingJump = true
          jumpHoldTime = 0f
          stretchY.value = 1.35f
          squashY.value = 1f
          jumpsRemaining.value -= 1
          coyoteTimeTimer = 0f // consume coyote jump immediately
          audioSynthesizer.playJump()
          if (jumpsRemaining.value == 1) {
            spawnDustParticles(playerX.value + playerWidth / 2f, playerY.value, 10)
          } else {
            spawnSparkles(playerX.value + playerWidth / 2f, playerY.value, 8)
          }
        }
      }
      GameState.DYING -> {
        // Ignore input during dying sequence
      }
      GameState.GAME_OVER -> {
        resetGame()
      }
    }
  }

  fun onPointerUp() {
    isHoldingJump = false
    if (gameState.value == GameState.PLAYING && isJumping.value && playerVy.value > 140f) {
      // Mario-style cutoff: early release dampens jump velocity
      playerVy.value = 140f
    }
  }

  private fun startGameRun() {
    resetGame()
    gameState.value = GameState.PLAYING
  }

  fun resetGame() {
    playerX.value = 100f
    playerY.value = 250f
    playerVy.value = 0f
    isJumping.value = false
    jumpsRemaining.value = 2
    isHoldingJump = false
    jumpHoldTime = 0f
    squashY.value = 1f
    stretchY.value = 1f
    score.value = 0
    deathFlashAlpha.value = 0f
    coyoteTimeTimer = maxCoyoteTime
    wasLaunchedBySteam = false

    collectedStars.value = 0
    isPowerUpActive.value = false
    powerUpTimeRemaining.value = 0f
    isMicroPaused.value = false
    microPauseTimer.value = 0f
    isFlashingPlayer.value = false

    platforms.clear()
    obstacles.clear()
    particles.clear()
    stars.clear()

    nextPlatformId = 0
    nextObstacleId = 0
    nextStarId = 0
    lastSliderSpawnX = 10000f
    lastStarSpawnX = 0f
    nextStarSpawnMinX = 10000f

    // Initial safe platform
    val initialPlatform = Platform(
      id = nextPlatformId++,
      x1 = 0f,
      x2 = 1200f,
      y = 200f
    )
    platforms.add(initialPlatform)
    lastPlatformMaxX = 1200f
    lastPlatformY = 200f

    // Set initial custom camera coordinates
    val targetCamX = playerX.value - 55f
    val targetCamY = playerY.value - 483f
    cameraX.value = targetCamX
    cameraY.value = targetCamY

    // Generate initial set of platforms
    generateMoreWorld()

    gameState.value = GameState.START
  }

  fun tickGame(elapsedSec: Float) {
    if (isMicroPaused.value) {
      microPauseTimer.value -= elapsedSec
      isFlashingPlayer.value = (System.currentTimeMillis() / 100) % 2 == 0L
      
      if (microPauseTimer.value <= 0f) {
        isMicroPaused.value = false
        isFlashingPlayer.value = false
        isPowerUpActive.value = true
        powerUpTimeRemaining.value = 6.0f
        collectedStars.value = 0
      }
      tickParticles(elapsedSec)
      return
    }

    if (gameState.value == GameState.DYING) {
      deathTimer -= elapsedSec
      if (deathFlashAlpha.value > 0f) {
        deathFlashAlpha.value = max(0f, deathFlashAlpha.value - elapsedSec * 2.5f)
      }
      tickParticles(elapsedSec)

      // Smooth camera interpolation in dying sequence
      val targetCamX = playerX.value - 55f
      val targetCamY = playerY.value - 483f
      cameraX.value = cameraX.value * 0.92f + targetCamX * 0.08f
      cameraY.value = cameraY.value * 0.91f + targetCamY * 0.09f

      if (deathTimer <= 0f) {
        gameState.value = GameState.GAME_OVER
      }
      return
    }

    if (gameState.value != GameState.PLAYING) {
      // Still need to tick flash or slide camera at start
      if (gameState.value == GameState.GAME_OVER && deathFlashAlpha.value > 0f) {
        deathFlashAlpha.value = max(0f, deathFlashAlpha.value - elapsedSec * 2.5f)
      }
      // Keep updating particles even when game is over
      tickParticles(elapsedSec)
      return
    }

    // Solve squash & stretch animation recovery
    if (squashY.value < 1f) {
      squashY.value = min(1f, squashY.value + elapsedSec * 3f)
    }
    if (stretchY.value > 1f) {
      stretchY.value = max(1f, stretchY.value - elapsedSec * 3.5f)
    }

    // Apply continuous horizontal sliding
    playerX.value += playerSpeedX * elapsedSec

    // Apply Vertical physics
    var currentGravity = gravity
    if (isHoldingJump && isJumping.value && playerVy.value > 0f) {
      jumpHoldTime += elapsedSec
      if (jumpHoldTime <= maxJumpHoldDuration) {
        currentGravity = glideGravity
        // Spawning upward floating charger visual dots
        if (Random.nextFloat() < 0.25f) {
          spawnUpwardChargeDot()
        }
      } else {
        isHoldingJump = false
      }
    }

    playerVy.value += currentGravity * elapsedSec
    val prevY = playerY.value
    playerY.value += playerVy.value * elapsedSec

    // Ground platform collision mapping
    var landed = false
    val pBoundsLeft = playerX.value + 6f
    val pBoundsRight = playerX.value + playerWidth - 6f

    // Check Steam Vent updates (continuous upward rising steam draft)
    var insideSteamDraft = false
    for (obs in obstacles) {
      if (obs.type == ObstacleType.STEAM_VENT) {
        val pLeft = playerX.value
        val pRight = playerX.value + playerWidth
        val pBottom = playerY.value

        if (pRight >= obs.x1 && pLeft <= obs.x2) {
          // Inside steam rising column horizontally!
          val colBottom = obs.y
          val colTop = obs.y + obs.height + 250f
          if (pBottom >= colBottom - 15f && pBottom <= colTop) {
            insideSteamDraft = true
            wasLaunchedBySteam = true
            // Continuous draft upward force: pushes the player upward
            if (playerVy.value < 850f) {
              playerVy.value = 850f
            }
            if (!isJumping.value) {
              isJumping.value = true
              stretchY.value = 1.3f
              squashY.value = 1f
              audioSynthesizer.playJump()
            }
            jumpsRemaining.value = 2 // Support double jump when flying over or leaving the steam draft column!

            // Spawn steam lift particles
            if (Random.nextFloat() < 0.28f) {
              spawnWindParticles(obs.x1 + (obs.x2 - obs.x1) / 2f, obs.y + obs.height)
            }
          }
        }
      }
    }

    // Normal platforms collision check if we didn't land inside steam draft zone
    val nowMs = System.currentTimeMillis()
    if (!insideSteamDraft) {
      for (platform in platforms) {
        val currX1 = platform.getDynamicX1(nowMs)
        val currX2 = platform.getDynamicX2(nowMs)
        if (pBoundsLeft < currX2 && pBoundsRight > currX1) {
          // Inside horizontal boundaries. Check vertical drop onto surface.
          if (playerVy.value <= 1e-4f && prevY >= platform.y - 12f && playerY.value <= platform.y + 6f) {
            playerY.value = platform.y
            playerVy.value = 0f
            landed = true
            jumpsRemaining.value = 2
            coyoteTimeTimer = maxCoyoteTime // Reset coyote window on platform touch
            wasLaunchedBySteam = false // Resets since they safely landed

            // If standing on a sliding platform, push the player horizontally with its movement delta
            if (platform.isSlider) {
              val prevX1 = platform.getDynamicX1((nowMs - elapsedSec * 1000f).toLong())
              val deltaSliderX = currX1 - prevX1
              playerX.value += deltaSliderX
            }

            if (isJumping.value) {
              isJumping.value = false
              jumpHoldTime = 0f
              squashY.value = 0.75f
              stretchY.value = 1f
              audioSynthesizer.playLand()
              spawnDustParticles(playerX.value + playerWidth / 2f, platform.y, 8)
            }
          }
        }
      }
    }

    // If the player left the platform (is in mid-air), but isn't set to jumping, they fell/slid off!
    if (!landed && !insideSteamDraft) {
      coyoteTimeTimer = max(0f, coyoteTimeTimer - elapsedSec)
      if (!isJumping.value) {
        isJumping.value = true
        if (coyoteTimeTimer > 0f) {
          jumpsRemaining.value = 2 // Coyote jumps remaining (can jump 2 more times: 1 ground + 1 double)
        } else {
          jumpsRemaining.value = 1 // Already left and coyote expired, only 1 double jump is left
        }
      } else {
        // If they are in the air and coyote timer runs out/expired, downgrade to 1 double-jump (unless boosted by steam turbine)
        if (jumpsRemaining.value == 2 && coyoteTimeTimer <= 0f && !wasLaunchedBySteam) {
          jumpsRemaining.value = 1
        }
      }
    }

    // Spike Collision Check
    val paddedLeft = playerX.value + 6f
    val paddedRight = playerX.value + playerWidth - 6f
    val paddedBottom = playerY.value
    val paddedTop = playerY.value + playerHeight - 4f

    val spikesToDestroy = mutableListOf<Obstacle>()
    var hitDeathSpike = false

    for (obs in obstacles) {
      if (obs.type == ObstacleType.SPIKE) {
        val sLeft = obs.x1
        val sRight = obs.x2
        val sBottom = obs.y
        val sTop = obs.y + obs.height

        // AABB overlap check with mild padding
        if (paddedRight > sLeft + 6f && paddedLeft < sRight - 6f) {
          if (paddedTop > sBottom + 2f && paddedBottom < sTop - 2f) {
            if (isPowerUpActive.value) {
              spikesToDestroy.add(obs)
              spawnSpikeDestructionParticles(obs.x1 + 22f, obs.y + 18f)
              audioSynthesizer.playLand()
            } else {
              hitDeathSpike = true
            }
          }
        }
      }
    }

    if (spikesToDestroy.isNotEmpty()) {
      obstacles.removeAll(spikesToDestroy)
    }

    if (hitDeathSpike) {
      triggerDeath()
      return
    }

    // Star collision logic
    val starRadius = 26f
    val playerRadius = 24f
    val pCenterX = playerX.value + playerWidth / 2f
    val pCenterY = playerY.value + playerHeight / 2f
    val collDist = starRadius + playerRadius
    val collDistSq = collDist * collDist

    val starsToCollect = mutableListOf<Star>()
    for (star in stars) {
      if (!star.isCollected) {
        val dx = pCenterX - star.x
        val dy = pCenterY - star.y
        if (dx * dx + dy * dy < collDistSq) {
          star.isCollected = true
          starsToCollect.add(star)
          collectedStars.value += 1
          spawnStarCollectionParticles(star.x, star.y)
          audioSynthesizer.playStarCollect() // play pleasant chime sound

          if (collectedStars.value >= 3) {
            isMicroPaused.value = true
            microPauseTimer.value = 0.8f // 800ms micro-pause
            isFlashingPlayer.value = true
            audioSynthesizer.playPowerUpTrigger()
          }
        }
      }
    }
    if (starsToCollect.isNotEmpty()) {
      stars.removeAll(starsToCollect)
    }

    // Power-up Timer tracking
    if (isPowerUpActive.value) {
      powerUpTimeRemaining.value -= elapsedSec
      if (powerUpTimeRemaining.value <= 0f) {
        isPowerUpActive.value = false
        powerUpTimeRemaining.value = 0f
        // After a power-up end, start spawning stars at a random distance of 50m (5000f) to 70m (7000f)
        nextStarSpawnMinX = playerX.value + Random.nextFloat() * 2000f + 5000f
      } else {
        // Spawn starry rainbow trail particles behind the player!
        spawnRainbowTrailParticles()
      }
    }

    // Falling into void checks
    val cameraFloor = cameraY.value - 120f
    if (playerY.value < cameraFloor || playerY.value < -250f) {
      triggerDeath()
      return
    }

    // Update real-time score based on progress
    // x distance in meters + Vertical climbs
    val currentScore = (playerX.value / 100f).toInt() + max(0, ((playerY.value - 200f) / 80f).toInt())
    score.value = max(score.value, currentScore)

    // World generation triggered on viewport extension
    if (playerX.value > lastPlatformMaxX - 1500f) {
      generateMoreWorld()
    }

    // Clean up far behind platforms & items
    cleanupBehindObjects()

    // Particles loop update
    tickParticles(elapsedSec)

    // Smooth camera interpolation in play loop
    val targetCamX = playerX.value - 55f
    val targetCamY = playerY.value - 483f
    cameraX.value = cameraX.value * 0.92f + targetCamX * 0.08f
    cameraY.value = cameraY.value * 0.91f + targetCamY * 0.09f
  }

  private fun triggerDeath() {
    gameState.value = GameState.DYING
    deathTimer = deathDelay
    deathFlashAlpha.value = 1f // Trigger maximum brief flash
    audioSynthesizer.playDeath()

    spawnExplosionParticles(playerX.value + playerWidth / 2f, playerY.value + playerHeight / 2f, 40)

    // Save final High Score to Room
    if (score.value > bestScore.value) {
      val finalScore = score.value
      viewModelScope.launch {
        repository.saveHighScore(finalScore)
      }
    }
  }

  private fun spawnExplosionParticles(x: Float, y: Float, count: Int) {
    repeat(count) {
      val angle = Random.nextFloat() * 2f * Math.PI.toFloat()
      val speed = Random.nextFloat() * 300f + 120f
      val vx = Math.cos(angle.toDouble()).toFloat() * speed
      val vy = Math.sin(angle.toDouble()).toFloat() * speed
      val size = Random.nextFloat() * 12f + 5f
      val lifeSec = Random.nextFloat() * 0.45f + 0.25f
      particles.add(
        Particle(
          x = x,
          y = y,
          vx = vx,
          vy = vy,
          size = size,
          alpha = 1f,
          maxLife = lifeSec,
          currentLife = 0f
        )
      )
    }
  }

  private fun spawnWindParticles(x: Float, y: Float) {
    repeat(2) {
      val vx = (Random.nextFloat() - 0.5f) * 60f
      val vy = Random.nextFloat() * 450f + 320f // fast upward speed
      val size = Random.nextFloat() * 6f + 2.5f
      val lifeSec = Random.nextFloat() * 0.42f + 0.22f
      val spreadX = (Random.nextFloat() - 0.5f) * 44f
      particles.add(
        Particle(
          x = x + spreadX,
          y = y,
          vx = vx,
          vy = vy,
          size = size,
          alpha = 0.85f,
          maxLife = lifeSec,
          currentLife = 0f
        )
      )
    }
  }

  private fun tickParticles(elapsedSec: Float) {
    particles.forEach { part ->
      part.currentLife += elapsedSec
      part.x += part.vx * elapsedSec
      part.y += part.vy * elapsedSec
      part.alpha = max(0f, 1f - (part.currentLife / part.maxLife))
    }
    particles.removeAll { it.currentLife >= it.maxLife }
  }

  private fun generateMoreWorld() {
    val difficulty = min(1f, playerX.value / 6500f) // difficulty scales up to 6500m

    // Generate upcoming bunch of 4 platforms
    repeat(4) {
      val platformId = nextPlatformId++

      // Balanced gaps: At early stage (diff=0) gaps are 110-155f. At late stage (diff=1) gaps are 120-295f.
      // This is dynamic, fair, and ensures high-jump and low-jump playability!
      val minGap = 110f + difficulty * 10f
      val maxGap = 155f + difficulty * 140f
      val gap = Random.nextFloat() * (maxGap - minGap) + minGap

      // Balanced vertical steps: step both up and down cleanly
      val minDeltaY = -25f
      val maxDeltaY = 35f + difficulty * 75f
      val deltaY = Random.nextFloat() * (maxDeltaY - minDeltaY) + minDeltaY

      // Platform width selection: Choose from EXACTLY 3 discrete lengths:
      // Long = 520f, Medium = 340f, Short = 180f
      val lengthLong = 520f
      val lengthMedium = 340f
      val lengthShort = 180f

      val randWidth = Random.nextFloat()
      val width = if (randWidth < (0.90f - difficulty * 0.75f)) {
        lengthLong
      } else if (randWidth < (0.95f - difficulty * 0.40f)) {
        lengthMedium
      } else {
        lengthShort
      }

      val platformX1 = lastPlatformMaxX + gap
      val platformX2 = platformX1 + width
      val platformY = lastPlatformY + deltaY

      // Slider appearance mechanism: slider platforms removed per instruction
      val isSlider = false
      val sRange = 0f
      val sSpeed = 0f

      // Save platform
      val newPlatform = Platform(
        id = platformId,
        x1 = platformX1,
        x2 = platformX2,
        y = platformY,
        isSlider = isSlider,
        slideRange = sRange,
        slideSpeed = sSpeed,
        initialX1 = platformX1
      )
      platforms.add(newPlatform)

      // Star Spawning Mechanism:
      // - Stars appear based on nextStarSpawnMinX (which starts at 100m/10000f, and becomes 50m-70m past power-up end)
      // - Disable star spawn when user has collected all 3 (starts power-up) until gone
      // - Spawn randomly above platforms or in the air, don't overlap, don't appear too frequently (1400f min distance)
      if (platformX1 >= nextStarSpawnMinX && !isPowerUpActive.value && !isMicroPaused.value && (platformX1 - lastStarSpawnX) >= 1400f) {
        val spawnChance = 0.65f
        if (Random.nextFloat() < spawnChance) {
          val starMargin = 40f
          val starSpawnRange = (width - starMargin * 2).coerceAtLeast(10f)
          val starX = platformX1 + starMargin + Random.nextFloat() * starSpawnRange
          // Randomly above platform or higher in the air
          val starY = platformY + 75f + Random.nextFloat() * 185f
          
          stars.add(
            Star(
              id = nextStarId++,
              x = starX,
              y = starY
            )
          )
          lastStarSpawnX = starX
        }
      }

      // Obstacles procedural balanced allocation depending on platform length
      // Do NOT put obstacles on top of sliding platforms to ensure fair landing physics
      val obstacleSpawnChance = when (width) {
        lengthShort -> 0.12f // very low chance of spikes on dangerous short platforms
        lengthMedium -> 0.18f + difficulty * 0.35f
        else -> 0.25f + difficulty * 0.45f // high probability on long platforms
      }

      if (!isSlider && Random.nextFloat() < obstacleSpawnChance) {
        val margin = 35f
        val obstacleZoneWidth = width - (margin * 2)

        if (width == lengthShort) {
          // On short platforms, ONLY allow single Spike for fair layout, and ONLY past 100m (10000f)
          if (platformX1 >= 10000f) {
            val obstacleX = platformX1 + width / 2f
            obstacles.add(
              Obstacle(
                id = nextObstacleId++,
                type = ObstacleType.SPIKE,
                x1 = obstacleX - 18f,
                x2 = obstacleX + 18f,
                y = platformY,
                height = 32f
              )
            )
          }
        } else if (obstacleZoneWidth > 40f) {
          // On Medium and Long platforms, distribute Spikes (past 100m) and Steam Vents (past 70m)
          val canSpawnSpikes = platformX1 >= 10000f
          val canSpawnVents = platformX1 >= 7000f

          if (canSpawnSpikes && canSpawnVents) {
            val spikeChance = 0.50f + difficulty * 0.30f
            val selector = Random.nextFloat()
            
            if (selector < spikeChance) {
              // Spike: hazard (only possible past 100m)
              val obstacleX = platformX1 + margin + Random.nextFloat() * obstacleZoneWidth
              obstacles.add(
                Obstacle(
                  id = nextObstacleId++,
                  type = ObstacleType.SPIKE,
                  x1 = obstacleX - 22f,
                  x2 = obstacleX + 22f,
                  y = platformY,
                  height = 36f
                )
              )
            } else {
              // Steam Vent: releases upward steam
              val ventWidth = 50f
              val ventX = platformX1 + margin + Random.nextFloat() * (obstacleZoneWidth - ventWidth).coerceAtLeast(1f)
              obstacles.add(
                Obstacle(
                  id = nextObstacleId++,
                  type = ObstacleType.STEAM_VENT,
                  x1 = ventX,
                  x2 = ventX + ventWidth,
                  y = platformY,
                  height = 24f // flat vent casing
                )
              )
            }
          } else if (canSpawnVents) {
            // Turbine (Steam Vent) only (since platformX1 is past 70m but before 100m)
            val ventWidth = 50f
            val ventX = platformX1 + margin + Random.nextFloat() * (obstacleZoneWidth - ventWidth).coerceAtLeast(1f)
            obstacles.add(
              Obstacle(
                id = nextObstacleId++,
                type = ObstacleType.STEAM_VENT,
                x1 = ventX,
                x2 = ventX + ventWidth,
                y = platformY,
                height = 24f // flat vent casing
              )
            )
          }
        }
      }

      // Record generator steps
      lastPlatformMaxX = platformX2
      lastPlatformY = platformY
    }
  }

  private fun cleanupBehindObjects() {
    val cutoffX = playerX.value - 1200f
    platforms.removeIf { it.x2 < cutoffX }
    obstacles.removeIf { it.x2 < cutoffX }
    stars.removeAll { it.x < cutoffX }
  }

  // Visual juice particle generators
  private fun spawnDustParticles(x: Float, y: Float, count: Int) {
    repeat(count) {
      val vx = (Random.nextFloat() - 0.5f) * 240f - 60f
      val vy = Random.nextFloat() * 120f + 20f
      val size = Random.nextFloat() * 7f + 3f
      val lifeSec = Random.nextFloat() * 0.25f + 0.15f
      particles.add(
        Particle(
          x = x,
          y = y,
          vx = vx,
          vy = vy,
          size = size,
          alpha = 1f,
          maxLife = lifeSec,
          currentLife = 0f
        )
      )
    }
  }

  private fun spawnSparkles(x: Float, y: Float, count: Int) {
    repeat(count) {
      val vx = (Random.nextFloat() - 0.3f) * 160f + 50f
      val vy = Random.nextFloat() * 320f + 100f
      val size = Random.nextFloat() * 9f + 4f
      val lifeSec = Random.nextFloat() * 0.4f + 0.2f
      particles.add(
        Particle(
          x = x,
          y = y,
          vx = vx,
          vy = vy,
          size = size,
          alpha = 1f,
          maxLife = lifeSec,
          currentLife = 0f
        )
      )
    }
  }

  private fun spawnUpwardChargeDot() {
    // Generate a single charge particle from the player base floating upside down
    val px = playerX.value + Random.nextFloat() * playerWidth
    val py = playerY.value + playerHeight
    val vx = (Random.nextFloat() - 0.5f) * 60f
    val vy = Random.nextFloat() * 90f + 110f
    val size = Random.nextFloat() * 4f + 2f
    val lifeSec = Random.nextFloat() * 0.3f + 0.15f
    particles.add(
      Particle(
        x = px,
        y = py,
        vx = vx,
        vy = vy,
        size = size,
        alpha = 0.9f,
        maxLife = lifeSec,
        currentLife = 0f
      )
    )
  }

  // Collection of star particles
  private fun spawnStarCollectionParticles(x: Float, y: Float) {
    val colors = listOf(
      Color(0xFFFF3333),
      Color(0xFFFF9933),
      Color(0xFFFFE633),
      Color(0xFF33FF33),
      Color(0xFF3333FF),
      Color(0xFFB333FF)
    )
    repeat(15) {
      val angle = Random.nextFloat() * 2f * Math.PI.toFloat()
      val speed = Random.nextFloat() * 200f + 70f
      val vx = Math.cos(angle.toDouble()).toFloat() * speed
      val vy = Math.sin(angle.toDouble()).toFloat() * speed
      val size = Random.nextFloat() * 11f + 4f
      val lifeSec = Random.nextFloat() * 0.45f + 0.2f
      val color = colors[Random.nextInt(colors.size)]
      particles.add(
        Particle(
          x = x,
          y = y,
          vx = vx,
          vy = vy,
          size = size,
          alpha = 1f,
          maxLife = lifeSec,
          currentLife = 0f,
          color = color,
          isStar = true
        )
      )
    }
  }

  // Spike explosion sparks
  private fun spawnSpikeDestructionParticles(x: Float, y: Float) {
    val colors = listOf(
      Color(0xFFFF4500), // Fire Orangered
      Color(0xFFFFD700), // Gold
      Color(0xFFFF8C00), // Dark Orange
      Color(0xFFFF3333)  // Red
    )
    repeat(16) {
      val angle = Random.nextFloat() * 2f * Math.PI.toFloat()
      val speed = Random.nextFloat() * 260f + 110f
      val vx = Math.cos(angle.toDouble()).toFloat() * speed
      val vy = Math.sin(angle.toDouble()).toFloat() * speed
      val size = Random.nextFloat() * 12f + 5f
      val lifeSec = Random.nextFloat() * 0.48f + 0.22f
      val color = colors[Random.nextInt(colors.size)]
      particles.add(
        Particle(
          x = x,
          y = y,
          vx = vx,
          vy = vy,
          size = size,
          alpha = 1f,
          maxLife = lifeSec,
          currentLife = 0f,
          color = color,
          isStar = false
        )
      )
    }
  }

  // Active power-up trail
  private fun spawnRainbowTrailParticles() {
    val colors = listOf(
      Color(0xFFFF3333),
      Color(0xFFFF9933),
      Color(0xFFFFE633),
      Color(0xFF33FF33),
      Color(0xFF3333FF),
      Color(0xFFB333FF)
    )
    // Spawn 2 trail particles per tick
    repeat(2) {
      val trailX = playerX.value + Random.nextFloat() * playerWidth
      val trailY = playerY.value + Random.nextFloat() * playerHeight
      val vx = -playerSpeedX * 0.35f + (Random.nextFloat() - 0.5f) * 80f
      val vy = (Random.nextFloat() - 0.5f) * 80f
      val size = Random.nextFloat() * 13f + 6f
      val lifeSec = Random.nextFloat() * 0.55f + 0.25f
      val color = colors[Random.nextInt(colors.size)]
      
      particles.add(
        Particle(
          x = trailX,
          y = trailY,
          vx = vx,
          vy = vy,
          size = size,
          alpha = 1.0f,
          maxLife = lifeSec,
          currentLife = 0f,
          color = color,
          isStar = Random.nextFloat() < 0.55f
        )
      )
    }
  }
}
