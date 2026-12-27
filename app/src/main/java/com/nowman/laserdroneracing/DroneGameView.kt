package com.nowman.laserdroneracing

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.*
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.sin
import kotlin.math.sqrt

class DroneGameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable, SensorEventListener {

    private var gameThread: Thread? = null
    private var isPlaying = false
    private val paint = Paint()
    private val backgroundColor = Color.parseColor("#1A1A1A")
    private var menuBgBitmap: Bitmap? = null
    private val menuBgRect = Rect()

    // --- 오디오 엔진 (자체 생성 드론음) ---
    private var audioTrack: AudioTrack? = null
    private var isAudioRunning = false
    private var audioThread: Thread? = null
    private var targetFrequency = 100f
    private var currentFrequency = 100f
    private var targetVolume = 0.0f
    private var currentVolume = 0.0f
    private var isCharging = false

    // --- 다채로운 네온 컬러 테마 ---
    private data class NeonTheme(val coreColor: Int, val midColor: Int, val glowColor: Int)
    private val neonThemes = listOf(
        NeonTheme(Color.WHITE, Color.parseColor("#FFC107"), Color.parseColor("#44FF9800")), // Orange
        NeonTheme(Color.WHITE, Color.parseColor("#00B0FF"), Color.parseColor("#4400E5FF")), // Blue
        NeonTheme(Color.WHITE, Color.parseColor("#F50057"), Color.parseColor("#44FF00E5")), // Pink
        NeonTheme(Color.WHITE, Color.parseColor("#76FF03"), Color.parseColor("#4400E676")), // Green
        NeonTheme(Color.WHITE, Color.parseColor("#D500F9"), Color.parseColor("#44AA00FF"))  // Purple
    )
    
    private val neonPink = Color.parseColor("#F50057")
    
    private val laserGlowPaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 60f; isAntiAlias = false }
    private val laserMidPaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 25f; isAntiAlias = false }
    private val laserCorePaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 6f; isAntiAlias = true }

    // --- 최적화를 위한 미리 파싱된 색상들 ---
    private val colorMeteorTailMid = Color.parseColor("#44FFEB3B")
    private val colorMeteorTailEnd = Color.parseColor("#FFFFEB3B")
    private val colorTrailCyan = Color.parseColor("#8800E5FF")
    private val colorDropZoneBase = Color.parseColor("#333333")
    private val colorGoalNeonCyan = Color.parseColor("#FF00E5FF")
    private val colorGoalNextGreen = Color.parseColor("#76FF03")
    private val colorGoalSelectPink = Color.parseColor("#F50057")
    private val colorWaterGlitter = Color.parseColor("#80E0F7FA")

    // --- 드론 및 기타 Paint ---
    private val droneBodyPaint = Paint().apply { 
        color = Color.parseColor("#FF00E5FF")
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    private val propPaint = Paint().apply { 
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }
    private val packagePaint = Paint().apply { color = Color.YELLOW; style = Paint.Style.FILL }
    private val dropZonePaint = Paint().apply { 
        color = Color.GREEN
        style = Paint.Style.STROKE
        strokeWidth = 8f
        isAntiAlias = true
    }
    private val groundPaint = Paint().apply { color = Color.parseColor("#333333"); style = Paint.Style.FILL }
    private val tunnelEdgePaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 5f; isAntiAlias = true }
    private val shieldPaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 5f; isAntiAlias = true }

    private var droneX = 200f; private var droneY = 300f; private var droneVX = 0f; private var droneVY = 0f
    private var packageX = 200f; private var packageY = 400f; private var packageVX = 0f; private var packageVY = 0f
    private val packageSize = 40f; private val ropeLength = 100f
    private var isPackageAttached = false

    // [최적화] 매 프레임 객체 생성 방지를 위한 재사용 객체들
    private val droneRect = RectF()
    private val packageRect = RectF()
    private val tempRect = RectF()
    private val bodyRect = RectF()
    private val batteryFrameRect = RectF()
    private val batteryFillRect = RectF()
    
    private var isGoalReached = false
    private var isFailPopupShowing = false
    private val goalPopupRect = RectF()
    private val nextLevelRect = RectF()
    private val levelSelectRect = RectF()
    private val retryRect = RectF()

    private var leftJoystick: Joystick? = null
    private var rightJoystick: Joystick? = null
    private val lasers = mutableListOf<Pair<RectF, Int>>()
    private val laserPath = Path() // [최적화] 모든 레이저를 하나의 Path로 결합
    private var dropZone = RectF()
    private var chargingStation = RectF()

    private var screenWidth = 0; private var screenHeight = 0
    private var worldWidth = 0f
    private var cameraX = 0f
    private var targetCameraX = 0f

    // --- 배터리 시스템 ---
    private var batteryLevel = 100f
    private var maxBattery = 100f
    private val batteryGaugePaint = Paint().apply { style = Paint.Style.FILL }
    private val batteryFramePaint = Paint().apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4f }

    // --- 레벨 및 별점 시스템 ---
    private var currentLevel = 1
    private var isBonusStage = false
    private var isLevelSelectShowing = true
    private var levelStars = Array(31) { IntArray(4) { 0 } } // 1~30레벨
    
    // --- 메뉴 스크롤 시스템 ---
    private var menuScrollY = 0f
    private var lastTouchY = 0f
    private var isScrolling = false
    private var currentRunExploded = false
    private var currentRunPackageDamaged = false
    private var currentRunUsedCharge = false
    
    // --- 보너스 스테이지 (CPU 레이싱) ---
    private var cpuX = 0f
    private var cpuY = 0f
    private var cpuVX = 0f
    private var cpuVY = 0f
    private val cpuPaint = Paint().apply { color = Color.RED; style = Paint.Style.FILL; isAntiAlias = true }
    private val splitLinePaint = Paint().apply { color = Color.WHITE; strokeWidth = 5f; style = Paint.Style.STROKE }
    private var bonusWin = false
    private var bonusTime = 0L
    private var cpuReturning = false
    private var userReturning = false

    // --- 레벨 13: 대형 운석 시스템 ---
    private enum class MeteorState { IDLE, WARNING, ACTIVE }
    private var largeMeteorState = MeteorState.IDLE
    private var largeMeteorX = 0f
    private var largeMeteorY = 0f
    private var largeMeteorVX = 0f
    private var largeMeteorIsTop = false
    private var largeMeteorWarningCount = 0
    private var lastLargeMeteorActionTime = 0L
    private val largeMeteorPath = Path() // 울퉁불퉁한 모양용
    private val largeMeteorPaint = Paint().apply { color = Color.parseColor("#E53935"); style = Paint.Style.FILL; isAntiAlias = true }
    private val warningPaint = Paint().apply { color = Color.parseColor("#44FF0000"); style = Paint.Style.FILL }

    // --- 레벨 14: 거대 바위 추격 시스템 ---
    private var rollingRockState = MeteorState.IDLE
    private var rollingRockX = 0f
    private var rollingRockY = 0f
    private var rollingRockAngle = 0f
    private var rollingRockWarningCount = 0
    private var lastRollingRockActionTime = 0L
    private var lastRollingRockSoundTime = 0L
    private var isRollingRockTriggered = false
    private val rollingRockPath = Path()
    private val rollingRockPaint = Paint().apply { color = Color.parseColor("#795548"); style = Paint.Style.FILL; isAntiAlias = true } // Brownish rock

    private val prefs = context.getSharedPreferences("DroneRacingPrefs", Context.MODE_PRIVATE)

    private val levelBoxPaint = Paint().apply { isAntiAlias = true }
    private val levelBoxStrokePaint = Paint().apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4f; isAntiAlias = true }
    private val connectionPaint = Paint().apply { color = Color.YELLOW; style = Paint.Style.STROKE; strokeWidth = 8f; isAntiAlias = true }
    private val starPaint = Paint().apply { isAntiAlias = true }
    
    private data class MeteorRock(val pos: PointF, var vx: Float)
    private val levelRects = Array(31) { RectF() }
    private val fallingRocks = mutableListOf<MeteorRock>()
    
    // --- 업그레이드 시스템 ---
    private var droneShieldLevel = 0
    private var batteryUpgradeLevel = 0
    private var packageShieldLevel = 0
    private var totalSpentStars = 0
    private var currentDroneShields = 0
    private var currentPackageShields = 0
    private var lastDroneShieldTime = 0L
    private var lastPackageDamageTime = 0L
    private val shopButtonRect = RectF()
    
    // --- 레벨 5: 움직이는 기둥 ---
    private data class MovingPillar(val x: Float, val baseY: Float, val w: Float, val h: Float) {
        var currentY: Float = baseY
        var offsetX: Float = 0f
        var isSoundPlayed: Boolean = false // 각 기둥별 사운드 재생 여부 추적
    }
    private val movingPillars = mutableListOf<MovingPillar>()
    private val pillarPaint = Paint().apply { isAntiAlias = true }
    
    private var windmillAngle = 0f
    private val windmillPaints = mutableListOf<Paint>()
    
    // 터널 코스용 Path
    private val tunnelPathTop = Path()
    private val tunnelPathBottom = Path()
    private val tunnelPathInternal = Path() // 알파벳 내부 섬/구조용 추가 Path
    
    // 보너스 스테이지용 Path
    private val bonusPathUserTop = Path()
    private val bonusPathUserBottom = Path()
    private val bonusPathCpuTop = Path()
    private val bonusPathCpuBottom = Path()

    // --- 드론 애니메이션 및 효과 변수 ---
    private var propAngle = 0f
    private var hoverTime = 0f
    private var hoverY = 0f
    private var glowPulse = 0f
    private var pulseDirection = 1f
    private var briefingStartTime = 0L
    private var lastBriefingSoundIdx = -1
    private var isGameStarting = false
    private var gameStartTime = 0L
    private var explosionTime = 0L
    private var lastBubbleSoundTime = 0L
    
    // 바람 효과 (잔상/트레일)
    private val windTrails = mutableListOf<PointF>()
    private val windTrailAlpha = mutableListOf<Int>()
    private val windPaint = Paint().apply { 
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }

    // --- 드론 잔상 효과 (이미지 스타일) ---
    private data class TrailPoint(val x: Float, val y: Float, val tilt: Float, var alpha: Int)
    private val droneTrails = mutableListOf<TrailPoint>()
    private val trailPaint = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    // --- CPU 잔상 효과 ---
    private val cpuTrails = mutableListOf<TrailPoint>()


    // --- 택배 파괴 효과 ---
    private data class PackageParticle(var x: Float, var y: Float, var vx: Float, var vy: Float, var alpha: Int)
    private val packageParticles = mutableListOf<PackageParticle>()
    private val packageParticlePaint = Paint().apply { color = Color.YELLOW; style = Paint.Style.FILL }

    // --- 물보라 효과 ---
    private data class WaterParticle(var x: Float, var y: Float, var vx: Float, var vy: Float, var alpha: Int)
    private val waterParticles = mutableListOf<WaterParticle>()
    private val waterPaint = Paint().apply { color = Color.parseColor("#AAFFFFFF"); style = Paint.Style.FILL }

    // --- 폭발 효과 시스템 ---
    private var isExploding = false
    private var isFalling = false
    private val particles = List(20) { PointF() }
    private val particleVelocities = List(20) { PointF() }
    private val particlePaint = Paint().apply { color = Color.parseColor("#FF00E5FF"); style = Paint.Style.FILL }

    // --- 폭죽(Firework) 시스템 ---
    private data class FireworkParticle(var x: Float, var y: Float, var vx: Float, var vy: Float, val color: Int, var alpha: Int)
    private var lastCrushSoundTime = 0L
    private var crushSoundResId = 0
    private val fireworkParticles = mutableListOf<FireworkParticle>()
    private val fireworkPaint = Paint().apply { style = Paint.Style.FILL }

    // --- 가속(Boost) 시스템 ---
    private var isBoostActive = false
    private val boostButtonRect = RectF()
    private val boostPaint = Paint().apply { 
        color = Color.parseColor("#66FF0000") // 더 투명한 레드 (ON 상태)
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    private val boostStrokePaint = Paint().apply {
        color = Color.parseColor("#88FFFFFF") // 반투명 화이트 테두리
        style = Paint.Style.STROKE
        strokeWidth = 4f
        isAntiAlias = true
    }

    // --- 360도 플립 시스템 ---
    private var isFlipping = false
    private var flipProgress = 0f
    private var flipBaseX = 0f
    private var flipBaseY = 0f
    private var lastFlipTime = 0L
    private val flipCooldownMillis = 3000L
    private val flipButtonRect = RectF()
    private val flipPaint = Paint().apply {
        color = Color.parseColor("#6600E5FF") // 반투명 시안
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    // --- 튜토리얼 시스템 ---
    private enum class TutorialStep { 
        NONE, MOVE_UP, MOVE_DOWN, MOVE_RIGHT, MOVE_LEFT, BOOST_ON, BOOST_OFF, FLIP_360, EXPLAIN_BATTERY, EXPLAIN_CHARGE, PICKUP_PACKAGE, DELIVER_PACKAGE, EXPLAIN_METEOR, 
        EXPLAIN_OBSTACLE, COMPLETED
    }
    private var currentTutorialStep = TutorialStep.NONE
    private var showGoodMessage = false
    private var goodMessageTime = 0L
    private var tutorialArrowAlpha = 255
    private var tutorialArrowDir = -1
    private val tutorialStartPoint = PointF()
    private var guideAnimTime = 0f

    // --- 배경 시스템 (패럴랙스 스크롤) ---
    private data class BgStar(val x: Float, val y: Float, val size: Float, val alpha: Int)
    private data class BgCloud(val x: Float, val y: Float, val scale: Float, val alpha: Int)
    private val backgroundStars = mutableListOf<BgStar>()
    private val backgroundClouds = mutableListOf<BgCloud>()
    
    // --- 설정 및 자이로 시스템 ---
    private var isGyroEnabled = false
    private var gyroX = 0f
    private var gyroY = 0f
    private var gyroBaseX = 0f
    private var gyroBaseY = 0f
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val settingsButtonRect = RectF()
    private val gearPaint = Paint().apply { color = Color.GRAY; style = Paint.Style.STROKE; strokeWidth = 5f; isAntiAlias = true }

    init {
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenWidth = width; screenHeight = height
        if (screenWidth == 0 || screenHeight == 0) return

        // 오디오 엔진 시작
        startAudio()

        // 원형 하우징 내부에서 한쪽 축으로만 움직이는 드론 스타일 조종기
        val housingRadius = 150f
        val stickRadius = 45f
        leftJoystick = Joystick(250f, screenHeight - 250f, housingRadius, stickRadius, true)
        rightJoystick = Joystick(screenWidth - 250f, screenHeight - 250f, housingRadius, stickRadius, false)
        
        // 가속 버튼 위치 설정
        val bWidth = 220f
        val bHeight = 120f
        boostButtonRect.set(screenWidth - 650f, screenHeight - 320f, screenWidth - 650f + bWidth, screenHeight - 320f + bHeight)

        // 360도 플립 버튼 위치 설정
        flipButtonRect.set(screenWidth - 650f, screenHeight - 180f, screenWidth - 650f + bWidth, screenHeight - 180f + bHeight)

        // 설정 및 상점 버튼 위치 (중앙 상단으로 이동)
        val centerX = screenWidth / 2f
        val bSize = 80f
        val gap = 20f
        
        shopButtonRect.set(centerX - bSize - gap/2f, 40f, centerX - gap/2f, 40f + bSize)
        settingsButtonRect.set(centerX + gap/2f, 40f, centerX + bSize + gap/2f, 40f + bSize)

        // 메뉴 배경 이미지 로드
        try {
            val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
            menuBgBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.back1, options)
        } catch (e: Exception) {
            Log.e("DroneGameView", "Error loading menu background", e)
        }

        generateBackground()
        loadStars()
        
        // 게임 시작 전 레벨 선택 화면 표시
        isLevelSelectShowing = true
        
        // 센서 리스너 등록
        accelSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        
        // 메인 스레드 시작 (레벨 선택 화면 렌더링을 위해)
        start()
    }

    private fun loadStars() {
        for (i in 1..30) {
            levelStars[i][0] = prefs.getInt("level_${i}_star0", 0)
            levelStars[i][1] = prefs.getInt("level_${i}_star1", 0)
            levelStars[i][2] = prefs.getInt("level_${i}_star2", 0)
            levelStars[i][3] = prefs.getInt("level_${i}_star3", 0)
        }
        droneShieldLevel = prefs.getInt("upgrade_drone_shield", 0)
        batteryUpgradeLevel = prefs.getInt("upgrade_battery", 0)
        packageShieldLevel = prefs.getInt("upgrade_package_shield", 0)
        totalSpentStars = prefs.getInt("total_spent_stars", 0)
    }

    private fun saveStars(level: Int) {
        val editor = prefs.edit()
        editor.putInt("level_${level}_star0", levelStars[level][0])
        editor.putInt("level_${level}_star1", levelStars[level][1])
        editor.putInt("level_${level}_star2", levelStars[level][2])
        editor.putInt("level_${level}_star3", levelStars[level][3])
        editor.apply()
    }
    
    private fun saveUpgrades() {
        val editor = prefs.edit()
        editor.putInt("upgrade_drone_shield", droneShieldLevel)
        editor.putInt("upgrade_battery", batteryUpgradeLevel)
        editor.putInt("upgrade_package_shield", packageShieldLevel)
        editor.putInt("total_spent_stars", totalSpentStars)
        editor.apply()
    }
    
    private fun generateBackground() {
        backgroundStars.clear()
        backgroundClouds.clear()
        val random = java.util.Random()
        repeat(100) {
            backgroundStars.add(BgStar(
                random.nextFloat() * screenWidth,
                random.nextFloat() * screenHeight,
                random.nextFloat() * 4f + 1f,
                random.nextInt(155) + 100
            ))
        }
        repeat(10) {
            backgroundClouds.add(BgCloud(
                random.nextFloat() * screenWidth,
                random.nextFloat() * screenHeight * 0.8f,
                random.nextFloat() * 0.8f + 0.5f,
                random.nextInt(80) + 40
            ))
        }
    }
    
    private fun getTotalStarsEarned(): Int {
        var count = 0
        for (i in 1..30) {
            for (s in 0..3) {
                if (levelStars[i][s] == 1) count++
            }
        }
        return count
    }

    private fun showLevelSelection() {
        isLevelSelectShowing = true
        isGoalReached = false
        stopAudio()
    }

    private fun initLevel(resetStats: Boolean = true) {
        isExploding = false
        isFalling = false
        isBoostActive = false
        isGoalReached = false
        isFailPopupShowing = false
        isFlipping = false
        flipProgress = 0f
        lastBriefingSoundIdx = -1
        
        cpuTrails.clear()
        droneTrails.clear()
        
        // 보너스 스테이지 판정 (5단위 레벨)
        isBonusStage = (currentLevel % 5 == 0)
        
        // 별점용 기록은 리스폰 시마다 초기화하여 "현재 시도"가 완벽하면 별 획득 가능하도록 함
        currentRunExploded = false
        currentRunPackageDamaged = false
        currentRunUsedCharge = false
        
        isLevelSelectShowing = false
        
        isGameStarting = true
        gameStartTime = System.currentTimeMillis()
        
        if (isBonusStage) {
            worldWidth = screenWidth.toFloat() * 9f // 3레벨 기준 3배 (3*3)
            droneX = 100f
            droneY = screenHeight * 0.25f // 상단 사용자
            cpuX = 100f
            cpuY = screenHeight * 0.75f // 하단 CPU
            droneVX = 0f; droneVY = 0f
            cpuVX = 0f; cpuVY = 0f
            cpuReturning = false
            userReturning = false
            batteryLevel = maxBattery
            isPackageAttached = false // 보너스는 레이싱만
            
            // 골인 지점 (링 통과를 위해 드롭존 위치를 공중으로 이동)
            // [수정] 아래에서 tunnelEnd 계산 후 다시 설정되지만 기본 위치 확보
            dropZone.set(worldWidth - 500f, screenHeight * 0.25f - 100f, worldWidth - 400f, screenHeight * 0.25f + 100f)
            
            // 이륙장 및 충전기 삭제는 RectF를 화면 밖으로 밀어냄으로써 처리
            chargingStation.setEmpty()
        } else {
            // 레벨 1은 1화면, 레벨 2부터는 3화면 길이로 확장
            worldWidth = if (currentLevel == 1) screenWidth.toFloat() else screenWidth.toFloat() * 3f

            // 이륙장 및 착륙장 위치 (조이스틱을 피해서 약간 오른쪽으로 배치)
            val zoneW = 300f
            val zoneH = 150f // 20% 축소 반영
            dropZone = RectF(550f, screenHeight - zoneH - 15f, 550f + zoneW, screenHeight - 15f)
        }
        
        // 충전소 위치 (1단계만 중앙, 나머지는 맵 끝 하단)
        chargingStation = if (currentLevel == 1) {
            RectF(worldWidth / 2f - 150f, screenHeight - 170f, worldWidth / 2f + 150f, screenHeight - 15f)
        } else if (!isBonusStage) {
            RectF(worldWidth - 450f, screenHeight - 170f, worldWidth - 150f, screenHeight - 15f)
        } else {
            RectF().apply { setEmpty() }
        }
        
        if (!isBonusStage) {
            droneX = dropZone.centerX()
            droneY = dropZone.top - 30f // 이륙장 위에 안착해서 시작
        }
        
        // 배터리 업그레이드 반영
        maxBattery = 100f * (1f + batteryUpgradeLevel * 0.2f)
        batteryLevel = maxBattery
        
        // 보호막 초기화 (보너스 스테이지에서는 0)
        currentDroneShields = if (isBonusStage) 0 else droneShieldLevel
        currentPackageShields = if (isBonusStage) 0 else packageShieldLevel
        lastDroneShieldTime = 0L
        lastPackageDamageTime = 0L

        cameraX = 0f
        targetCameraX = 0f

        // 엔진 소리 초기화 (정지 상태로 시작)
        targetFrequency = 100f
        currentFrequency = 100f
        targetVolume = 0f
        currentVolume = 0f

        if (!isBonusStage) {
            // 튜토리얼 및 택배 설정
            if (currentLevel == 1) {
                showWelcomeGuide()
                currentTutorialStep = TutorialStep.MOVE_UP
                tutorialStartPoint.set(droneX, droneY)
                showGoodMessage = false
                gameStartTime = Long.MAX_VALUE // 팝업 닫기 전까지 멈춤
            } else if (currentLevel == 6) {
                // 레벨 6: 잠수(물 저항) 안내 팝업
                showDiveGuide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE // 팝업 닫기 전까지 멈춤
            } else if (currentLevel == 7) {
                // 레벨 7: 플립 활용 안내 팝업
                showFlipGuide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE
            } else if (currentLevel == 8) {
                // 레벨 8: 압착기 안내 팝업
                showLevel8Guide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE
            } else if (currentLevel == 9) {
                // 레벨 9: 압착기 & 홍수 콜라보 안내 팝업
                showLevel9Guide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE
            } else if (currentLevel == 11) {
                // 레벨 11: 별똥별 안내 팝업
                showMeteorGuide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE // 팝업 닫기 전까지 멈춤
            } else if (currentLevel == 12) {
                // 레벨 12: 대형 운석 안내
                showLevel12Guide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE
            } else if (currentLevel == 16) {
                // 레벨 16: 솟아오르는 기둥 안내 팝업
                showPillarGuide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE
            } else if (currentLevel == 13) {
                // 레벨 13: 별똥별 폭풍 안내 팝업
                showLevel13Guide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE
            } else if (currentLevel == 14) {
                // 레벨 14: 거대 바위 안내
                showLevel14Guide()
                currentTutorialStep = TutorialStep.NONE
                gameStartTime = Long.MAX_VALUE
            } else {
                currentTutorialStep = TutorialStep.NONE
            }

            // 택배 물건을 맵 맨 끝 중앙에 배치 (가서 가져와야 함)
            packageX = worldWidth - 200f
            packageY = screenHeight / 2f
            isPackageAttached = false
        } else {
            // 보너스 스테이지 (레이싱) 튜토리얼 (레벨 5에서만 최초 안내)
            if (currentLevel == 5) {
                showRaceGuide()
                gameStartTime = Long.MAX_VALUE // 팝업 닫기 전까지 멈춤
            }
            currentTutorialStep = TutorialStep.NONE
        }
        
        droneVX = 0f; droneVY = 0f; packageVX = 0f; packageVY = 0f
        
        // 레벨 12 초기화
        if (currentLevel == 12) {
            largeMeteorState = MeteorState.IDLE
            lastLargeMeteorActionTime = System.currentTimeMillis()
            generateLargeMeteorPath()
        }

        // 레벨 14 초기화
        if (currentLevel == 14) {
            rollingRockState = MeteorState.IDLE
            isRollingRockTriggered = false
            generateRollingRockPath()
        }

        synchronized(lasers) {
            lasers.clear()
            fallingRocks.clear()
            movingPillars.clear()
            windmillAngle = 0f
            tunnelPathTop.reset()
            tunnelPathBottom.reset()
            tunnelPathInternal.reset()

            val themeIndex = (currentLevel - 1) % neonThemes.size

            if (isBonusStage) {
                // 상단 사용자 코스 경계 및 하단 CPU 코스 경계
                val count = 80
                val tunnelStart = 1500f
                val tunnelEnd = worldWidth - 1000f
                val segmentWidth = (tunnelEnd - tunnelStart) / count
                val gap = if (currentLevel == 15) 150f else 200f // 레벨 10 등에서 폭 확대 (150 -> 200)

                bonusPathUserTop.reset(); bonusPathUserBottom.reset()
                bonusPathCpuTop.reset(); bonusPathCpuBottom.reset()

                for (i in 0..count) {
                    val x = tunnelStart + i * segmentWidth
                    
                    // 레벨 5는 완전 직선 코스, 그 외 보너스 스테이지는 S자 곡선 코스
                    val frequency = if (currentLevel == 5) 0.0 else 0.4
                    val amplitude = screenHeight * 0.12f
                    
                    val uCenterY: Float
                    val cCenterY: Float

                    // [수정] 레벨 15: 중간 지점에서 유턴/교차하는 매커니즘 구현
                    if (currentLevel == 15) {
                        val midPoint = count / 2
                        val transitionArea = 10 // 교차 지점 버퍼 (부드러움을 위해 확대)
                        
                        val userLaneY: Float
                        val cpuLaneY: Float
                        
                        if (i < midPoint - transitionArea) {
                            userLaneY = screenHeight * 0.25f
                            cpuLaneY = screenHeight * 0.75f
                        } else if (i > midPoint + transitionArea) {
                            userLaneY = screenHeight * 0.75f
                            cpuLaneY = screenHeight * 0.25f
                        } else {
                            // 교차 지점 (사선 연결 -> S자 곡선 연결로 개선)
                            val p = (i - (midPoint - transitionArea)).toFloat() / (transitionArea * 2)
                            // 부드러운 S자 교차 (Cosine Interpolation)
                            val cosP = (1f - Math.cos(p * Math.PI).toFloat()) / 2f
                            userLaneY = screenHeight * 0.25f + (screenHeight * 0.5f) * cosP
                            cpuLaneY = screenHeight * 0.75f - (screenHeight * 0.5f) * cosP
                        }
                        
                        uCenterY = userLaneY + (sin(i.toDouble() * frequency) * amplitude).toFloat()
                        cCenterY = cpuLaneY + (sin(i.toDouble() * frequency) * amplitude).toFloat()

                        // [수정] 벽이 상하단에 딱 붙고 중간에 띄워진 느낌을 없애기 위해 외곽 라인을 가장자리로 고정
                        // 안쪽 라인(uCenterY+gap, cCenterY-gap)만 물결치게 하여 중앙 분리대를 형성
                        val uInnerY = uCenterY + gap
                        val cInnerY = cCenterY - gap

                        if (i == 0) {
                            bonusPathUserTop.moveTo(x, 15f) // 상단 끝에 고정
                            bonusPathUserBottom.moveTo(x, uInnerY)
                            bonusPathCpuTop.moveTo(x, cInnerY)
                            bonusPathCpuBottom.moveTo(x, screenHeight - 15f) // 하단 끝에 고정
                        } else {
                            bonusPathUserTop.lineTo(x, 15f)
                            bonusPathUserBottom.lineTo(x, uInnerY)
                            bonusPathCpuTop.lineTo(x, cInnerY)
                            bonusPathCpuBottom.lineTo(x, screenHeight - 15f)
                        }

                        // 충돌 판정 (중앙 분리대 및 상하단 좁은 경계)
                        if (i < count) {
                            // 상단/하단 얇은 레이저 (가장자리 충돌용)
                            lasers.add(Pair(RectF(x, 0f, x + segmentWidth, 15f), themeIndex))
                            lasers.add(Pair(RectF(x, screenHeight - 15f, x + segmentWidth, screenHeight.toFloat()), themeIndex))
                            
                            // 중앙 분리대 (유동적 두께)
                            val wallTop = Math.min(uInnerY, cInnerY)
                            val wallBottom = Math.max(uInnerY, cInnerY)
                            if (wallTop < wallBottom) {
                                lasers.add(Pair(RectF(x, wallTop, x + segmentWidth, wallBottom), themeIndex))
                            }
                        }

                        // 레벨 15의 중앙 분리대 (섬 형태) - 위 로직에 통합됨
                    } else {
                        // 레벨 5는 직선, 레벨 10 등은 굴곡 코스 (난이도 원복)
                        val currentFreq = if (currentLevel == 5) 0.0 else 0.4
                        val currentAmp = if (currentLevel == 5) 0f else screenHeight * 0.12f
                        val gap = 200f // 총 400px 폭

                        // 굴곡에 따른 중심선 계산
                        uCenterY = (screenHeight * 0.25f) + (sin(i.toDouble() * currentFreq) * currentAmp).toFloat()
                        cCenterY = (screenHeight * 0.75f) + (sin(i.toDouble() * currentFreq) * currentAmp).toFloat()

                        val uTopY = uCenterY - gap
                        val uBotY = uCenterY + gap
                        val cTopY = cCenterY - gap
                        val cBotY = cCenterY + gap

                        if (i == 0) {
                            bonusPathUserTop.moveTo(x, 0f); bonusPathUserTop.lineTo(x, uTopY)
                            bonusPathUserBottom.moveTo(x, uBotY); bonusPathUserBottom.lineTo(x, cTopY)
                            bonusPathCpuTop.moveTo(x, uBotY); bonusPathCpuTop.lineTo(x, cTopY)
                            bonusPathCpuBottom.moveTo(x, cBotY); bonusPathCpuBottom.lineTo(x, screenHeight.toFloat())
                        } else {
                            bonusPathUserTop.lineTo(x, uTopY)
                            bonusPathUserBottom.lineTo(x, uBotY)
                            bonusPathCpuTop.lineTo(x, cTopY)
                            bonusPathCpuBottom.lineTo(x, cBotY)
                        }

                        if (i < count) {
                            // 1. 상단 벽 (0 ~ 터널 상단)
                            lasers.add(Pair(RectF(x, -500f, x + segmentWidth, uTopY), themeIndex))
                            // 2. 중앙 분리대 (사용자 터널 하단 ~ CPU 터널 상단)
                            lasers.add(Pair(RectF(x, uBotY, x + segmentWidth, cTopY), themeIndex))
                            // 3. 하단 벽 (CPU 터널 하단 ~ 화면 끝)
                            lasers.add(Pair(RectF(x, cBotY, x + segmentWidth, screenHeight + 500f), themeIndex))
                        }
                    }
                }
                
                if (currentLevel != 15) {
                    bonusPathUserTop.lineTo(tunnelEnd, 0f); bonusPathUserTop.close()
                    bonusPathUserBottom.lineTo(tunnelEnd, screenHeight * 0.5f - 30f); bonusPathUserBottom.close()
                    bonusPathCpuTop.lineTo(tunnelEnd, screenHeight * 0.5f + 30f); bonusPathCpuTop.close()
                    bonusPathCpuBottom.lineTo(tunnelEnd, screenHeight.toFloat()); bonusPathCpuBottom.close()
                } else {
                    // 레벨 15는 중앙 분리대를 섬 형태로 닫음
                    if (!bonusPathUserBottom.isEmpty) {
                        bonusPathUserBottom.close()
                        bonusPathCpuTop.close()
                    }
                }
                
                // 골인 링 위치 업데이트 (레벨 15는 돌아왔을 때의 위치인 상단 출발점으로 변경)
                val endFreq = if (currentLevel == 5) 0.0 else 0.4
                val finalUserLaneY = screenHeight * 0.25f
                val endUserCenterY = finalUserLaneY + (sin(count.toDouble() * endFreq) * (screenHeight * 0.12f)).toFloat()
                
                val laneHeight: Float
                val laneCenter: Float
                
                if (currentLevel == 15) {
                    // 레벨 15: 상단 끝 15f와 중앙 분리대 uInnerY 사이
                    val uInnerY = endUserCenterY + gap
                    laneHeight = uInnerY - 15f
                    laneCenter = (15f + uInnerY) / 2f
                } else {
                    // 레벨 5, 10 등: uTopY와 uBotY 사이 (2 * gap)
                    laneHeight = 2 * gap
                    laneCenter = endUserCenterY
                }

                val ringSize = laneHeight * 0.8f // 통로의 80% 크기

                if (currentLevel == 15) {
                    // 유턴 코스: 골인 지점은 사용자 출발지점(상단)
                    dropZone.set(100f, laneCenter - ringSize/2, 250f, laneCenter + ringSize/2)
                } else {
                    dropZone.set(tunnelEnd, laneCenter - ringSize/2, tunnelEnd + 100f, laneCenter + ringSize/2)
                }
                
                // 외벽 보강
                lasers.add(Pair(RectF(0f, 0f, worldWidth, 15f), themeIndex))
                lasers.add(Pair(RectF(0f, screenHeight - 15f, worldWidth, screenHeight.toFloat()), themeIndex))
            } else {
                // 공통 경계 레이저 (worldWidth까지 확장)
                // [수정] 레벨 12, 13은 상하 경계가 없는 오픈 코스
                if (currentLevel != 12 && currentLevel != 13) {
                    lasers.add(Pair(RectF(0f, 0f, worldWidth, 15f), themeIndex))
                    lasers.add(Pair(RectF(0f, screenHeight - 15f, worldWidth, screenHeight.toFloat()), themeIndex))
                }
                
                // 단계별 레이저 코스 생성 (worldWidth에 맞춰 분산 배치)
                when (currentLevel) {
                    1 -> {
                        for (i in 0 until 2) {
                            val x = 1500f + i * 1200f // 1200 -> 1500으로 시작 위치 조정하여 이륙장과 거리 확보
                            val h = screenHeight * 0.35f
                            lasers.add(Pair(if (i % 2 == 0) RectF(x, 0f, x + 25f, h) else RectF(x, screenHeight - h, x + 25f, screenHeight.toFloat()), themeIndex))
                        }
                    }
                    2 -> { // 지그재그 (worldWidth 전체에 걸쳐 생성)
                        val count = 8
                        val spacing = (worldWidth - 2000f) / count // 간격 조정
                        for (i in 0 until count) {
                            val x = 1600f + i * spacing // 시작 위치 조정
                            val gapY = (screenHeight / 2f) + (if (i % 2 == 0) -120f else 120f)
                            // [수정] 세로폭 20% 확대 (200f -> 240f)
                            lasers.add(Pair(RectF(x, 0f, x + 30f, gapY - 240f), themeIndex))
                            lasers.add(Pair(RectF(x, gapY + 240f, x + 30f, screenHeight.toFloat()), themeIndex))
                        }
                    }
                    3 -> { // 연속적인 가로 곡선 터널 코스
                        val count = 60 // 부드러운 곡선을 위해 조각 수 상향
                        val tunnelStart = 1200f // 시작 지점(550~850)을 완전히 벗어난 곳에서 터널 시작
                        val tunnelEnd = worldWidth - 600f
                        val segmentWidth = (tunnelEnd - tunnelStart) / count
                        // 통로 폭(gap)을 기존보다 약 20% 넓게 설정 (기존 280f -> 336f 수준으로 상향)
                        val gap = 336f - (currentLevel * 10f)

                        tunnelPathTop.reset()
                        tunnelPathBottom.reset()
                        
                        tunnelPathTop.moveTo(tunnelStart, 0f)
                        tunnelPathBottom.moveTo(tunnelStart, screenHeight.toFloat())

                        for (i in 0..count) {
                            val x = tunnelStart + i * segmentWidth
                            val frequency = 0.3 // 곡선을 좀 더 완만하게
                            val amplitude = screenHeight * 0.25f
                            val centerY = (sin(i.toDouble() * frequency) * amplitude + screenHeight / 2).toFloat()
                            
                            if (i == 0) {
                                tunnelPathTop.lineTo(x, centerY - gap)
                                tunnelPathBottom.lineTo(x, centerY + gap)
                            } else {
                                tunnelPathTop.lineTo(x, centerY - gap)
                                tunnelPathBottom.lineTo(x, centerY + gap)
                            }

                            // 충돌 판정용 데이터 (보이지 않는 레이저로 활용)
                            if (i < count) {
                                lasers.add(Pair(RectF(x, 0f, x + segmentWidth, centerY - gap), themeIndex))
                                lasers.add(Pair(RectF(x, centerY + gap, x + segmentWidth, screenHeight.toFloat()), themeIndex))
                            }
                        }
                        
                        tunnelPathTop.lineTo(tunnelEnd, 0f)
                        tunnelPathTop.close()
                        
                        tunnelPathBottom.lineTo(tunnelEnd, screenHeight.toFloat())
                        tunnelPathBottom.close()
                    }
                    4 -> { // 레벨 4: W자 / 지그재그(Zig-Zag) 코스
                        val tunnelStart = 1200f
                        val tunnelEnd = worldWidth - 600f
                        val tunnelWidth = tunnelEnd - tunnelStart
                        val centerY = screenHeight / 2f
                        val gap = 240f // 기존 200f에서 20% 넓게 수정 (난이도 하향)
                        
                        // W자 굴곡 포인트 (Progress 0.0 ~ 1.0 에 따른 Y 위치 배율)
                        val points = listOf(0.5f, 0.2f, 0.8f, 0.2f, 0.8f, 0.5f)
                        val sectionWidth = tunnelWidth / (points.size - 1)

                        tunnelPathTop.reset()
                        tunnelPathBottom.reset()
                        
                        tunnelPathTop.moveTo(tunnelStart, 0f)
                        tunnelPathBottom.moveTo(tunnelStart, screenHeight.toFloat())

                        for (i in 0 until points.size) {
                            val currX = tunnelStart + i * sectionWidth
                            val currY = points[i] * screenHeight
                            
                            tunnelPathTop.lineTo(currX, currY - gap)
                            tunnelPathBottom.lineTo(currX, currY + gap)
                            
                            // 충돌 판정 (이전 포인트와 현재 포인트 사이를 사선으로 연결)
                            if (i > 0) {
                                val prevX = tunnelStart + (i - 1) * sectionWidth
                                val prevY = points[i - 1] * screenHeight
                                addDiagonalCollisions(prevX, prevY - gap, currX, currY - gap, 0f, true, themeIndex)
                                addDiagonalCollisions(prevX, prevY + gap, currX, currY + gap, screenHeight.toFloat(), false, themeIndex)
                            }
                        }
                        
                        tunnelPathTop.lineTo(tunnelEnd, 0f)
                        tunnelPathTop.close()
                        tunnelPathBottom.lineTo(tunnelEnd, screenHeight.toFloat())
                        tunnelPathBottom.close()
                    }
                    6 -> { // 레벨 6: 동굴 수직 낙하 & 급상승 (V자 / 드롭 코스)
                        val tunnelStart = 1200f
                        val tunnelEnd = worldWidth - 600f
                        val tunnelWidth = tunnelEnd - tunnelStart
                        val gap = 220f // 수직 이동을 위해 약간 넉넉한 폭 보장

                        // V자 굴곡 포인트: 진입(상단) -> 급하강(바닥 근처) -> 급상승(상단) -> 출구(상단)
                        // 0.15f는 상단(천장 근처), 0.85f는 하단(바닥 근처)
                        val points = listOf(0.15f, 0.15f, 0.85f, 0.15f, 0.15f)
                        val sectionWidth = tunnelWidth / (points.size - 1)

                        tunnelPathTop.reset()
                        tunnelPathBottom.reset()
                        
                        tunnelPathTop.moveTo(tunnelStart, 0f)
                        tunnelPathBottom.moveTo(tunnelStart, screenHeight.toFloat())

                        for (i in 0 until points.size) {
                            val currX = tunnelStart + i * sectionWidth
                            val currY = points[i] * screenHeight
                            
                            tunnelPathTop.lineTo(currX, currY - gap)
                            tunnelPathBottom.lineTo(currX, currY + gap)
                            
                            if (i > 0) {
                                val prevX = tunnelStart + (i - 1) * sectionWidth
                                val prevY = points[i - 1] * screenHeight
                                addDiagonalCollisions(prevX, prevY - gap, currX, currY - gap, 0f, true, themeIndex)
                                addDiagonalCollisions(prevX, prevY + gap, currX, currY + gap, screenHeight.toFloat(), false, themeIndex)
                            }
                        }
                        
                        tunnelPathTop.lineTo(tunnelEnd, 0f)
                        tunnelPathTop.close()
                        tunnelPathBottom.lineTo(tunnelEnd, screenHeight.toFloat())
                        tunnelPathBottom.close()
                        
                        // 중간 지점 충전소 제거 (기본 위치인 맵 끝으로 유지됨)
                    }
                    in 7..29 -> {
                        // 레벨 8, 9, 12, 13은 특수 레벨이므로 알파벳 장애물 생성을 건너뜀
                        if (currentLevel != 8 && currentLevel != 9 && currentLevel != 12 && currentLevel != 13) {
                            val letter = 'A' + (currentLevel - 7)
                            addAlphabetObstacles(letter, themeIndex)
                        }
                    }
                    else -> { // 고난이도 (30단계)
                        val steps = 15
                        val stepX = (worldWidth - 1500f) / steps
                        for (i in 0 until steps) {
                            val x = 1100f + i * stepX
                            val centerY = (sin(i.toDouble() * 0.4) * (screenHeight * 0.2) + screenHeight / 2).toFloat()
                            val gap = 250f - (currentLevel * 5f)
                            lasers.add(Pair(RectF(x, 0f, x + 40f, centerY - gap), themeIndex))
                            lasers.add(Pair(RectF(x, centerY + gap, x + 40f, screenHeight.toFloat()), themeIndex))
                        }
                    }
                }
            }
        }

        // [수정] 레벨 13: 별똥별 비 대피소 코스 전용 장애물 생성
        if (currentLevel == 13) {
            synchronized(lasers) {
                tunnelPathTop.reset(); tunnelPathBottom.reset(); tunnelPathInternal.reset()
                
                // 넓은 대피소(지붕) 배치
                val tunnelStart = 1200f
                val tunnelEnd = worldWidth - 600f
                val roofWidth = 300f // 800 -> 300 (더 좁게 수정)
                val roofHeight = 60f
                val roofCount = 8 // 개수 약간 늘림 (좁아졌으므로)
                val spacing = (tunnelEnd - tunnelStart - roofWidth) / (roofCount - 1)
                
                val themeIndexLv13 = (currentLevel - 1) % neonThemes.size
                
                for (i in 0 until roofCount) {
                    val rx = tunnelStart + i * spacing
                    val ry = if (i % 2 == 0) screenHeight * 0.35f else screenHeight * 0.65f
                    
                    // [수정] 뾰족한 지붕 물리 충돌 등록 (삼각형 형태)
                    // ry + roofHeight가 바닥면이고, 거기서부터 roofHeight만큼 위로 솟은 삼각형
                    addTriangleCollisions(rx, ry + roofHeight, rx + roofWidth, roofHeight, themeIndexLv13)
                    
                    // 시각적 Path (삼각형) - 물리 엔진과 일치하게 수정
                    val roofPath = Path()
                    roofPath.moveTo(rx, ry + roofHeight)        // 왼쪽 하단
                    roofPath.lineTo(rx + roofWidth / 2f, ry)    // 중앙 상단 (뽀쪽한 부분)
                    roofPath.lineTo(rx + roofWidth, ry + roofHeight) // 오른쪽 하단
                    roofPath.close()
                    tunnelPathInternal.addPath(roofPath)
                }
            }
        }

        // 레벨 16 이상: 움직이는 기둥 추가
        if (currentLevel >= 16 || currentLevel == 8 || currentLevel == 9) {
            val pillarCount = when (currentLevel) {
                8 -> 1
                9 -> 4
                else -> 6
            }
            val pillarStart = 1200f
            val pillarEnd = worldWidth - 1000f
            
            // 레벨 9: 압착기들을 서로 붙여서 배치
            val pW_Lv9 = 800f
            val spacing = if (currentLevel == 9) pW_Lv9 else if (pillarCount > 1) (pillarEnd - pillarStart) / (pillarCount - 1) else 0f
            
            for (i in 0 until pillarCount) {
                val x = if (currentLevel == 8) 1300f else pillarStart + i * spacing
                if (currentLevel == 8 || currentLevel == 9) {
                    val pW = if (currentLevel == 8) 4225f else pW_Lv9
                    val topPillar = MovingPillar(x, 0f, pW, screenHeight * 0.5f)
                    val bottomPillar = MovingPillar(x, screenHeight.toFloat(), pW, screenHeight * 0.5f)
                    
                    if (currentLevel == 9 && i % 2 == 1) {
                        topPillar.offsetX = 2000f
                        bottomPillar.offsetX = 2000f
                    }
                    
                    movingPillars.add(topPillar)
                    movingPillars.add(bottomPillar)
                } else {
                    movingPillars.add(MovingPillar(x, screenHeight.toFloat(), 60f, screenHeight * 0.6f))
                }
            }
        }

        // 11단계 이상: 떨어지는 바위 생성
        if (currentLevel >= 11 && currentLevel != 15 && currentLevel != 14) {
            val rockCount = if (currentLevel == 13) 100 else (currentLevel * 0.7f).toInt()
            val speedY = (if (currentLevel == 13) 14f else (5f + 11 * 0.5f)) * 0.7f * 0.8f
            val initialVX = if (isPackageAttached) speedY * 0.5f else -speedY * 0.5f
            for (i in 0 until rockCount) {
                // 초기 Y 위치를 더 다양하게 분산시켜 별똥별이 시간차를 두고 쏟아지게 함
                val startY = if (currentLevel == 13) -(Math.random() * 2000f).toFloat() else -200f * (i % 3 + 1)
                fallingRocks.add(MeteorRock(PointF(900f + i * (worldWidth / rockCount), startY), initialVX))
            }
        }

        // 드롭존을 맵의 시작 지점 하단에 배치 (출발지로 돌아와야 함)
        // [이미 위에서 설정함]

        // [최적화] 레이저 Path 생성 로직 제거 (더 이상 사용 안 함)
    }

    private fun start() { 
        if (isPlaying) return // [최적화] 이미 실행 중이면 중복 실행 방지
        isPlaying = true
        gameThread = Thread(this)
        gameThread?.start() 
    }
    private fun stop() { 
        isPlaying = false
        try {
            gameThread?.join(500) // [최적화] 최대 0.5초 대기 후 종료
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        gameThread = null
    }

    override fun run() {
        while (isPlaying) {
            val startTime = System.currentTimeMillis()
            
            update()
            draw()
            
            val frameTime = System.currentTimeMillis() - startTime
            val sleepTime = (16 - frameTime).coerceAtLeast(0)
            if (sleepTime > 0) {
                Thread.sleep(sleepTime)
            }
        }
    }

    private fun update() {
        if (isLevelSelectShowing) {
            targetVolume = 0f
            currentVolume = 0f
            return
        }

        if (isGameStarting) {
            if (System.currentTimeMillis() - gameStartTime > 2500L) {
                isGameStarting = false
            } else {
                leftJoystick?.reset()
                rightJoystick?.reset()
            }
        }

        // --- 보너스 스테이지 CPU 로직 ---
        if (isBonusStage && !isGameStarting && !isGoalReached && !isExploding) {
            // CPU 이동 (레벨이 높을수록 기본 속도 및 가속도 상향)
            // [수정] 레벨 15에서는 사용자 일반 속도(부스터X)의 80% 수준으로 하향 조정
            val baseSpeed = if (currentLevel == 15) 15f else 30f + (currentLevel / 5f) * 2.5f
            val currentCpuVX = when (currentLevel) {
                5 -> 32f
                10 -> baseSpeed * 0.7f // 30% 느리게
                else -> baseSpeed
            }
            
            // 유저 유턴 체크 (레벨 15 전용)
            if (currentLevel == 15 && !userReturning && droneX > worldWidth - 1000f) {
                userReturning = true
            }

            if (currentLevel == 15) {
                // 레벨 15 유턴 로직: 끝에 도달하면 돌아옴
                if (!cpuReturning) {
                    cpuVX = currentCpuVX
                    if (cpuX > worldWidth - 800f) {
                        cpuReturning = true
                    }
                } else {
                    cpuVX = -currentCpuVX
                }
                
                // Y 위치 계산 (교차 및 유턴 반영)
                val tunnelStart = 1500f
                val tunnelEnd = worldWidth - 1000f
                val frequency = 0.4
                val amplitude = screenHeight * 0.12f
                
                // CPU 레인 계산 (교차 지점 포함)
                val cpuBaseLaneY: Float
                if (cpuX < tunnelStart + (tunnelEnd - tunnelStart) * 0.5f) {
                    // 전반전: 하단(교차 전) 또는 하단(유턴 후 돌아오는 중이면 - 근데 유턴은 tunnelEnd 이후임)
                    cpuBaseLaneY = if (!cpuReturning) screenHeight * 0.75f else screenHeight * 0.25f
                } else {
                    // 후반전: 상단(교차 후) 또는 상단(유턴 후 막 돌아온 시점)
                    cpuBaseLaneY = if (!cpuReturning) screenHeight * 0.25f else screenHeight * 0.75f
                }
                
                if (cpuX >= tunnelStart && cpuX <= tunnelEnd) {
                    val progress = (cpuX - tunnelStart) / (tunnelEnd - tunnelStart)
                    val count = 80
                    val i = progress * count
                    
                    // 더 부드러운 교차를 위해 i를 기반으로 laneY를 한 번 더 계산 (initLevel과 동일하게)
                    // [수정] 이제 returning 상태와 무관하게 공간적으로 레인 위치를 결정 (가다가 교차했으면 돌아올 때 다시 교차함)
                    val midPoint = count / 2
                    val transitionArea = 10f
                    val currentLaneY = if (i < midPoint - transitionArea) {
                        screenHeight * 0.75f
                    } else if (i > midPoint + transitionArea) {
                        screenHeight * 0.25f
                    } else {
                        val p = (i - (midPoint - transitionArea)) / (transitionArea * 2)
                        // 부드러운 S자 교차 (Cosine Interpolation)
                        val cosP = (1f - Math.cos(p * Math.PI).toFloat()) / 2f
                        screenHeight * 0.75f - (screenHeight * 0.5f) * cosP
                    }
                    cpuY = currentLaneY + (sin(i.toDouble() * frequency) * amplitude).toFloat()
                } else {
                    // 터널 밖에서는 가까운 레인 유지
                    cpuY = if (cpuX < tunnelStart) screenHeight * 0.75f else screenHeight * 0.25f
                }
            } else {
                // 일반 보너스 스테이지 로직
                cpuVX = currentCpuVX
                val tunnelStart = 1500f
                val tunnelEnd = worldWidth - 1000f
                val frequency = if (currentLevel == 5) 0.0 else 0.4
                val amplitude = if (currentLevel == 5) 0f else screenHeight * 0.12f
                if (cpuX >= tunnelStart && cpuX <= tunnelEnd) {
                    val progress = (cpuX - tunnelStart) / (tunnelEnd - tunnelStart)
                    val count = 80
                    val i = progress * count
                    cpuY = (screenHeight * 0.75f) + (sin(i.toDouble() * frequency) * amplitude).toFloat()
                } else {
                    cpuY = screenHeight * 0.75f
                }
            }
            
            cpuX += cpuVX
            
            // --- CPU 잔상 데이터 업데이트 ---
            if (Math.abs(cpuVX) > 0.5f) {
                cpuTrails.add(0, TrailPoint(cpuX, cpuY, 0f, 100))
            }
            
            val cpuTrailIterator = cpuTrails.iterator()
            while (cpuTrailIterator.hasNext()) {
                val trail = cpuTrailIterator.next()
                trail.alpha -= 8
                if (trail.alpha <= 0) cpuTrailIterator.remove()
            }
            
            // CPU 승리 체크 (레벨 15는 돌아왔을 때)
            if (currentLevel == 15) {
                if (cpuReturning && cpuX < dropZone.right) {
                    bonusWin = false
                    gameOver(false)
                }
            } else if (cpuX > dropZone.left) {
                bonusWin = false
                gameOver(false)
            }
        }

        // 폭죽 업데이트
        if (fireworkParticles.isNotEmpty()) {
            val iterator = fireworkParticles.iterator()
            while (iterator.hasNext()) {
                val p = iterator.next()
                p.x += p.vx
                p.y += p.vy
                p.vy += 0.2f // 중력
                p.alpha -= 5
                if (p.alpha <= 0) {
                    iterator.remove()
                }
            }
        }

        // 택배 파편 업데이트
        if (packageParticles.isNotEmpty()) {
            val pIterator = packageParticles.iterator()
            while (pIterator.hasNext()) {
                val p = pIterator.next()
                p.x += p.vx
                p.y += p.vy
                p.vy += 0.3f // 중력
                p.alpha -= 8
                if (p.alpha <= 0) {
                    pIterator.remove()
                }
            }
        }

        // 물보라 파편 업데이트
        if (waterParticles.isNotEmpty()) {
            val wIterator = waterParticles.iterator()
            while (wIterator.hasNext()) {
                val p = wIterator.next()
                p.x += p.vx
                p.y += p.vy
                p.vy += 0.2f // 중력
                p.alpha -= 5
                if (p.alpha <= 0) {
                    wIterator.remove()
                }
            }
        }

        if (isExploding) {
            updateExplosion()
            // 1.2초 후 실패 팝업 표시 (자동 리스폰 대신)
            if (!isFailPopupShowing && System.currentTimeMillis() - explosionTime > 1200L) {
                isFailPopupShowing = true
                briefingStartTime = System.currentTimeMillis()
            }
            return
        }
        
        if (isGoalReached) {
            val elapsedTime = System.currentTimeMillis() - briefingStartTime
            val briefingDelay = 800L
            val starCount = if (isBonusStage) 2 else 4
            for (i in 0 until starCount) {
                if (elapsedTime > (i + 1) * briefingDelay && lastBriefingSoundIdx < i) {
                    playPickupSound()
                    lastBriefingSoundIdx = i
                }
            }
            return
        }

        // 착륙 상태 체크 (드론이 착륙장 범위 내에 있고, 바닥에 닿아 있으며, 수직 속도가 없는 경우)
        val droneBottom = droneY + hoverY + 30f
        val isOnDropZone = (droneX + 50f > dropZone.left && droneX - 50f < dropZone.right && 
                          Math.abs(droneBottom - dropZone.top) < 10f && droneVY >= 0f)
        val isOnChargingStation = (droneX + 50f > chargingStation.left && droneX - 50f < chargingStation.right && 
                          Math.abs(droneBottom - chargingStation.top) < 10f && droneVY >= 0f)
        val isOnGround = isOnDropZone || isOnChargingStation

        // 충전소 급속 충전 로직
        if (isOnChargingStation && batteryLevel < maxBattery && !isFalling) {
            batteryLevel += 0.8f // 급속 충전 속도
            if (batteryLevel > maxBattery) batteryLevel = maxBattery
            triggerChargingEffect(droneX, droneY + hoverY)
            currentRunUsedCharge = true
            isCharging = true
        } else {
            isCharging = false
        }

        // 360도 플립 업데이트
        if (isFlipping) {
            flipProgress += 0.03f // 약간 더 천천히 진행하여 무적 시간 확보
            if (flipProgress >= 1f) {
                isFlipping = false
                flipProgress = 0f
            } else {
                val direction = if (isPackageAttached) -1f else 1f
                val angle = flipProgress * 2.0 * Math.PI * direction
                val radius = 100f // 회전 반경
                val moveDistance = 300f // 기존 160f에서 상향하여 더 멀리 전진 (약 드론 4개 길이)
                
                // 회전하며 전진/후진하는 물리 연산
                droneX = flipBaseX + (Math.sin(angle) * radius).toFloat() + (flipProgress * moveDistance * direction)
                droneY = flipBaseY + (Math.cos(angle) * radius).toFloat() - radius
                
                droneVX = 0f
                droneVY = 0f
            }
        }

        // 가속 여부에 따른 속도 및 배터리 소모 배율
        var moveMultiplier = 1.0f
        var batteryMultiplier = 1.0f
        if (isBoostActive && batteryLevel > 0 && !isFalling) {
            moveMultiplier = 1.8f
            batteryMultiplier = 1.0f
        }

        // [수정] 조이스틱 및 자이로 역할 분담
        if (!isFalling && !isFlipping && !isGameStarting) {
            leftJoystick?.let {
                // 좌측 조이스틱: 가로(X축) 이동 담당
                droneVX += it.horizontalPercent * 1.8f * moveMultiplier // 1.44 -> 1.8 상향
            }
            rightJoystick?.let {
                // 우측 조이스틱: 세로(Y축) 이동 담당
                droneVY += it.verticalPercent * 1.8f * moveMultiplier // 1.44 -> 1.8 상향
            }

            // 자이로 조작 반영 (활성화된 경우)
            if (isGyroEnabled) {
                // 스마트폰을 기울여서 조종 (패드가 숨겨지므로 감도를 약간 높임)
                val gx = (gyroX - gyroBaseX).coerceIn(-5f, 5f)
                val gy = (gyroY - gyroBaseY).coerceIn(-5f, 5f)
                droneVX += gx * 0.3f * moveMultiplier
                droneVY += gy * 0.3f * moveMultiplier
            }
        } else if (isFalling) {
            // 배터리 방전 시 중력 적용 (추락)
            droneVY += 0.8f
        }

        // 튜토리얼 체크
        if (currentTutorialStep != TutorialStep.NONE && currentTutorialStep != TutorialStep.COMPLETED) {
            // 강제 건너뛰기: 택배를 이미 획득했다면 배송 단계로 즉시 이동
            if (isPackageAttached && currentTutorialStep.ordinal < TutorialStep.DELIVER_PACKAGE.ordinal) {
                currentTutorialStep = TutorialStep.DELIVER_PACKAGE
                tutorialStartPoint.set(droneX, droneY)
                showGoodMessage = false
            }

            val threshold = 150f // 실제 이동해야 할 거리 (픽셀)
            val check = when (currentTutorialStep) {
                TutorialStep.MOVE_UP -> tutorialStartPoint.y - droneY > threshold
                TutorialStep.MOVE_DOWN -> droneY - tutorialStartPoint.y > threshold
                TutorialStep.MOVE_RIGHT -> droneX - tutorialStartPoint.x > threshold
                TutorialStep.MOVE_LEFT -> tutorialStartPoint.x - droneX > threshold
                TutorialStep.BOOST_ON -> isBoostActive
                TutorialStep.BOOST_OFF -> !isBoostActive
                TutorialStep.FLIP_360 -> isFlipping
                else -> false
            }
            
            if (check && !showGoodMessage) {
                showGoodMessage = true
                goodMessageTime = System.currentTimeMillis()
            }
            
            if (showGoodMessage && System.currentTimeMillis() - goodMessageTime > 1000) {
                showGoodMessage = false
                currentTutorialStep = when (currentTutorialStep) {
                    TutorialStep.MOVE_UP -> TutorialStep.MOVE_DOWN
                    TutorialStep.MOVE_DOWN -> TutorialStep.MOVE_RIGHT
                    TutorialStep.MOVE_RIGHT -> TutorialStep.MOVE_LEFT
                    TutorialStep.MOVE_LEFT -> TutorialStep.BOOST_ON
                    TutorialStep.BOOST_ON -> TutorialStep.BOOST_OFF
                    TutorialStep.BOOST_OFF -> TutorialStep.FLIP_360
                    TutorialStep.FLIP_360 -> TutorialStep.EXPLAIN_BATTERY
                    TutorialStep.EXPLAIN_BATTERY -> TutorialStep.EXPLAIN_CHARGE
                    TutorialStep.EXPLAIN_CHARGE -> TutorialStep.EXPLAIN_OBSTACLE
                    TutorialStep.EXPLAIN_OBSTACLE -> TutorialStep.PICKUP_PACKAGE
                    TutorialStep.PICKUP_PACKAGE -> TutorialStep.DELIVER_PACKAGE
                    TutorialStep.DELIVER_PACKAGE -> TutorialStep.COMPLETED
                    TutorialStep.EXPLAIN_METEOR -> TutorialStep.COMPLETED
                    else -> TutorialStep.COMPLETED
                }
                tutorialStartPoint.set(droneX, droneY)
                
                // 설명 단계에서는 시간 기준점 초기화
                if (currentTutorialStep == TutorialStep.EXPLAIN_BATTERY || currentTutorialStep == TutorialStep.EXPLAIN_CHARGE || 
                    currentTutorialStep == TutorialStep.EXPLAIN_METEOR || currentTutorialStep == TutorialStep.EXPLAIN_OBSTACLE) {
                    goodMessageTime = System.currentTimeMillis()
                }
            }
        }
        
        // 픽업 및 배송 단계 체크
        if (currentTutorialStep == TutorialStep.PICKUP_PACKAGE && isPackageAttached) {
            showGoodMessage = true
            goodMessageTime = System.currentTimeMillis()
        }

        // 배터리, 충전, 별똥별, 장애물 설명 단계 특수 처리: 3초간 풍선 보여준 후 GOOD 표시
        if ((currentTutorialStep == TutorialStep.EXPLAIN_BATTERY || currentTutorialStep == TutorialStep.EXPLAIN_CHARGE || 
            currentTutorialStep == TutorialStep.EXPLAIN_METEOR || currentTutorialStep == TutorialStep.EXPLAIN_OBSTACLE) && !showGoodMessage) {
            if (System.currentTimeMillis() - goodMessageTime > 3000) {
                showGoodMessage = true
                goodMessageTime = System.currentTimeMillis()
            }
        }

        // 물리 연산 (마찰 및 이동) 및 월드 경계 제한
        var friction = 0.94f
        val timeSec = System.currentTimeMillis() / 1000.0
        
        // 레벨 9 전용: 수위가 높아졌다 낮아졌다 하는 동적 수위 계산
        val dynamicWaterSurfaceY = if (currentLevel == 9) {
            // 화면 중간(0.5)에서 하단(0.8) 사이를 왕복 (주기 약 5초)
            // [수정] 수위를 20% 더 높임 (0.65f -> 0.52f, amplitude 0.15f -> 0.18f)
            val baseLevel = screenHeight * 0.52f
            val amplitude = screenHeight * 0.18f
            baseLevel + (sin(timeSec * 1.2) * amplitude).toFloat()
        } else {
            screenHeight * 0.7f
        }
        
        // 레벨 6~10 바다 환경에서의 수중 저항 및 물보라
        val droneActualY = droneY + hoverY
        if (currentLevel in 6..10 && !isBonusStage && droneActualY > dynamicWaterSurfaceY) {
            friction = 0.82f // 수중 저항 (속도 감소)
            if (Math.abs(droneVX) > 1f || Math.abs(droneVY) > 1f) {
                // [수정] 수면 근처(80px 이내)일 때만 수면에 물보라를 생성하고, 깊이 있을 때는 드론 위치에서 기포가 발생하도록 수정
                val splashY = if (droneActualY - dynamicWaterSurfaceY < 80f) {
                    dynamicWaterSurfaceY
                } else {
                    droneActualY
                }
                triggerWaterSplash(droneX, splashY)
            }
        }
        
        droneVX *= friction; droneVY *= friction
        droneX = (droneX + droneVX).coerceIn(70f, worldWidth - 70f)
        droneY += droneVY

        // [수정] 착륙장(DropZone 및 ChargingStation) 물리 충돌 처리 (통과 방지 및 착륙 허용)
        val onDropZoneX = droneX + 50f > dropZone.left && droneX - 50f < dropZone.right
        val onChargingStationX = droneX + 50f > chargingStation.left && droneX - 50f < chargingStation.right
        
        if (onDropZoneX || onChargingStationX) {
            val targetZone = if (onDropZoneX) dropZone else chargingStation
            val dBottom = droneY + hoverY + 30f
            if (dBottom > targetZone.top && droneY < targetZone.top && droneVY >= 0) {
                droneY = targetZone.top - 30f - hoverY
                droneVY = 0f
            }
        }

        // 부드러운 화면 스크롤 로직
        if (worldWidth > screenWidth) {
            // 드론이 화면 중앙(0.5)을 넘어서면 카메라가 따라감 (좌우 대칭 스크롤)
            targetCameraX = (droneX - screenWidth * 0.5f).coerceIn(0f, worldWidth - screenWidth)
            cameraX += (targetCameraX - cameraX) * 0.08f
        }

        if (isPackageAttached) {
            val dx = droneX - packageX; val dy = (droneY + ropeLength) - packageY
            packageVX += dx * 0.12f; packageVY += dy * 0.12f + 0.6f
            packageVX *= 0.90f; packageVY *= 0.90f
            packageX += packageVX; packageY += packageVY

            // [수정] 택배 상자도 착륙장(DropZone 및 ChargingStation)에 물리적으로 안착하도록 처리
            val pOnDropZoneX = packageX > dropZone.left && packageX < dropZone.right
            val pOnChargingStationX = packageX > chargingStation.left && packageX < chargingStation.right
            
            if (pOnDropZoneX || pOnChargingStationX) {
                val targetZone = if (pOnDropZoneX) dropZone else chargingStation
                val packageBottom = packageY + packageSize / 2
                if (packageBottom > targetZone.top && packageY < targetZone.top && packageVY >= 0) {
                    packageY = targetZone.top - packageSize / 2
                    packageVY = 0f
                }
            }
        } else {
            // 택배 획득 체크 (드론과 거리가 가까우면 획득)
            val dist = sqrt((droneX - packageX) * (droneX - packageX) + (droneY + hoverY - packageY) * (droneY + hoverY - packageY))
            if (dist < 80f) {
                isPackageAttached = true
                playPickupSound()
                // 레벨 14 전용: 복귀 시 바위 재트리거를 위해 플래그 리셋
                if (currentLevel == 14) {
                    isRollingRockTriggered = false
                    rollingRockState = MeteorState.IDLE
                }
            }
        }

        // 프로펠러 회전 각도 및 호버링 업데이트 (공중에 있을 때만)
        if (!isOnGround) {
            propAngle += 30f
            if (propAngle >= 360f) propAngle = 0f

            hoverTime += 0.15f
            if (Math.abs(droneVX) < 0.5f && Math.abs(droneVY) < 0.5f) {
                hoverY = Math.sin(hoverTime.toDouble()).toFloat() * 5f
            } else {
                hoverY *= 0.9f // 이동 중에는 호버링 효과 감소
            }
        } else {
            hoverY = 0f
            // 바닥에 있을 때는 프로펠러 각도 고정 (회전 멈춤)
        }

        // 네온 글로우 펄스 효과
        glowPulse += 0.05f * pulseDirection
        if (glowPulse > 1f || glowPulse < 0f) pulseDirection *= -1f
        
        laserGlowPaint.alpha = (50 + (glowPulse * 40)).toInt() // 50~90 범위에서 변화

        // 가이드 화살표 애니메이션 시간 업데이트
        guideAnimTime += 0.05f
        if (guideAnimTime > 1f) guideAnimTime = 0f

        // 드론 바람 효과 업데이트 (공중에 있을 때만)
        if (!isOnGround && (Math.abs(droneVX) > 2f || Math.abs(droneVY) > 2f)) {
            windTrails.add(0, PointF(droneX, droneY + hoverY))
            windTrailAlpha.add(0, 150)
        }
        
        for (idx in windTrails.indices.reversed()) {
            val newAlpha = windTrailAlpha[idx] - 10
            if (newAlpha <= 0) {
                windTrails.removeAt(idx)
                windTrailAlpha.removeAt(idx)
            } else {
                windTrailAlpha[idx] = newAlpha
            }
        }

        // --- 드론 잔상 데이터 업데이트 ---
        // 이동 중이며 부스터가 활성화된 경우 또는 플립 중인 경우 잔상 추가
        if ((isBoostActive || isFlipping) && (Math.abs(droneVX) > 0.5f || Math.abs(droneVY) > 0.5f || isFlipping)) {
            val tilt = if (isFlipping) {
                val direction = if (isPackageAttached) -1f else 1f
                flipProgress * 360f * direction
            } else {
                (droneVX * 2f).coerceIn(-30f, 30f)
            }
            droneTrails.add(0, TrailPoint(droneX, droneY + hoverY, tilt, if (isFlipping) 180 else 100))
        }
        
        // 잔상 수명(알파값) 감소 및 제거
        val trailIterator = droneTrails.iterator()
        while (trailIterator.hasNext()) {
            val trail = trailIterator.next()
            trail.alpha -= 8 
            if (trail.alpha <= 0) {
                trailIterator.remove()
            }
        }

        // 레벨 16 이상 또는 레벨 8, 9: 움직이는 기둥 업데이트
        if (currentLevel >= 16 || currentLevel == 8 || currentLevel == 9) {
            val cycleTime = if (currentLevel == 8 || currentLevel == 9) 4000L else 6000L
            val currentTime = System.currentTimeMillis()
            
            for (i in movingPillars.indices) {
                val pillar = movingPillars[i]
                if (currentLevel == 8 || currentLevel == 9) {
                    // 레벨 8, 9: 벌어졌다 쿵 하고 좁아지는 압착기 (상하 대칭)
                    // 레벨 9의 2번 구간은 엇박자(2초 차이) 적용
                    val offset = if (currentLevel == 9) pillar.offsetX.toLong() else 0L
                    val time = (currentTime + offset) % cycleTime

                    // 사운드 트리거 로직 (각 기둥의 상대적 시간에 맞춤)
                    if (time < 3500L) {
                        pillar.isSoundPlayed = false
                    } else if (time >= 3500L && time < 3800L && !pillar.isSoundPlayed) {
                        // 상단 기둥일 때만 대표로 소리 재생 (상하 대칭이므로 한 번만 나게 함)
                        if (pillar.baseY == 0f) {
                            playCrushSound()
                        }
                        pillar.isSoundPlayed = true
                    }

                    val isTop = pillar.baseY == 0f
                    when {
                        time < 2500L -> { // 2.5초간 천천히 벌어짐
                            val p = time / 2500f
                            // 벌어짐: currentY가 화면 밖으로 나감 (여유 있게 벌어짐)
                            pillar.currentY = if (isTop) pillar.h * (1 - p) else pillar.baseY - pillar.h * (1 - p)
                        }
                        time < 3500L -> { // 1초간 대기 (완전 벌어진 상태)
                            pillar.currentY = if (isTop) 0f else pillar.baseY
                        }
                        time < 3800L -> { // 0.3초만에 쿵! (중간 지점까지 급속 압착)
                            val p = (time - 3500L) / 300f
                            // p=1일 때 pillar.h 만큼 이동하여 중간에서 만남
                            pillar.currentY = if (isTop) pillar.h * p else pillar.baseY - pillar.h * p
                        }
                        else -> { // 좁아진 상태 유지
                            pillar.currentY = if (isTop) pillar.h else pillar.baseY - pillar.h
                        }
                    }
                } else {
                    // 기존 기둥 로직
                    val time = currentTime % cycleTime
                    when {
                        time < 500L -> { // 0.5초간 흔들림
                            pillar.offsetX = (Math.random() * 6 - 3).toFloat()
                            pillar.currentY = pillar.baseY
                        }
                        time < 1500L -> { // 1초간 상승
                            val p = (time - 500L) / 1000f
                            pillar.offsetX = 0f
                            pillar.currentY = pillar.baseY - pillar.h * p
                        }
                        time < 3000L -> { // 정점에서 유지
                            pillar.currentY = pillar.baseY - pillar.h
                        }
                        time < 4500L -> { // 1.5초간 하강
                            val p = (time - 3000L) / 1500f
                            pillar.currentY = (pillar.baseY - pillar.h) + pillar.h * p
                        }
                        else -> { // 바닥에서 대기
                            pillar.currentY = pillar.baseY
                        }
                    }
                }
            }
        }

        // 11단계 이상: 바위(별똥별) 대각선 낙하 업데이트 (게임 시작 후부터 작동)
        if (currentLevel >= 11 && !isGameStarting) {
            synchronized(lasers) {
                for (rock in fallingRocks) {
                    val speedY = (if (currentLevel == 13) 14f else (5f + 11 * 0.5f)) * 0.7f * 0.8f
                    
                    rock.pos.y += speedY
                    rock.pos.x += rock.vx // 이미 결정된 개별 속도(방향) 유지

                    // [수정] 레벨 13 특수 로직: 별똥별이 지붕(lasers)에 닿으면 빗방울이 튀듯 효과 발생 후 리스폰
                    var hitObstacle = false
                    if (currentLevel == 13) {
                        for (laserPair in lasers) {
                            val laser = laserPair.first
                            // 지붕의 뾰족한 부분(실제 충돌 박스들)에 닿았는지 체크
                            if (laser.contains(rock.pos.x, rock.pos.y)) {
                                // 빗방울 튀는 효과 (파티클 생성)
                                triggerMeteorSplash(rock.pos.x, rock.pos.y)
                                hitObstacle = true
                                break
                            }
                        }
                    }
                    
                    // 화면 하단이나 좌우 경계를 벗어나거나 지붕에 닿으면 리스폰
                    if (rock.pos.y > screenHeight || rock.pos.x > worldWidth || rock.pos.x < -200f || hitObstacle) {
                        // 리스폰 위치를 더 높게 설정하여 끊임없이 내려오는 느낌 강조
                        rock.pos.y = if (currentLevel == 13) -(Math.random() * 800f).toFloat() else -200f
                        // 리스폰 시점에만 현재 택배 상태에 맞춰 방향(vx) 갱신
                        rock.vx = if (isPackageAttached) speedY * 0.5f else -speedY * 0.5f
                        
                        if (isPackageAttached) {
                            rock.pos.x = (Math.random() * worldWidth * 1.5).toFloat() - (worldWidth * 0.25f)
                        } else {
                            rock.pos.x = (Math.random() * worldWidth * 1.5).toFloat()
                        }
                    }
                }
            }
        }

        // 16단계 이상: 풍차 회전
        if (currentLevel >= 16) {
            windmillAngle += 1f + (currentLevel - 15) * 0.5f
        }

        if (batteryLevel <= 0) {
            batteryLevel = 0f
            isFalling = true
            isBoostActive = false
            
            // 엔진 정지 효과음
            targetFrequency = 50f
            targetVolume = 0.1f
            
            // 바닥이나 착륙장에 닿으면 폭발 (착륙장 범위 포함 체크)
            val droneBottom = droneY + hoverY + 30f
            val onAnySurface = droneBottom > screenHeight - 15f || isOnGround
            
            if (onAnySurface) {
                triggerExplosion()
                return
            }
        } else {
            // 조이스틱 조작 여부에 따른 효과음 실시간 생성 파라미터 조절 및 배터리 소모
            if (isFlipping) {
                // 플립 중에는 급격한 피치 변화로 "휘릭" 하는 효과음 유도
                targetFrequency = 300f + (sin(flipProgress.toDouble() * Math.PI) * 600).toFloat()
                targetVolume = 0.9f
            } else if (!isOnGround && !isGameStarting) {
                if (leftJoystick?.isPressed == true || rightJoystick?.isPressed == true) {
                    targetFrequency = if (isBoostActive) 250f else 180f 
                    targetVolume = if (isBoostActive) 0.7f else 0.5f
                    
                    // 배터리 소모: 움직일 때 (가속 시 2배 소모)
                    batteryLevel -= 0.12f * batteryMultiplier
                } else {
                    targetFrequency = 100f // 대기 시 저음
                    targetVolume = 0.2f    // 대기 시 저음

                    // 배터리 소모: 제자리 호버링 (움직일 때의 10% 수준, 초당 약 0.72% 소모)
                    batteryLevel -= 0.012f
                }
            } else {
                // 바닥에 있을 때는 엔진 정지 및 소모 없음
                targetFrequency = 50f
                targetVolume = 0.0f
            }
        }
        
        // 부드러운 주파수/볼륨 전이
        currentFrequency += (targetFrequency - currentFrequency) * 0.1f
        currentVolume += (targetVolume - currentVolume) * 0.1f

        // --- 조이스틱 동적 투명도 처리 ---
        leftJoystick?.let {
            val dist = sqrt(Math.pow((droneX - cameraX - it.centerX).toDouble(), 2.0) + Math.pow((droneY - it.centerY).toDouble(), 2.0)).toFloat()
            it.alphaFactor = if (dist < 250f) 0.3f else 1.0f
        }
        rightJoystick?.let {
            val dist = sqrt(Math.pow((droneX - cameraX - it.centerX).toDouble(), 2.0) + Math.pow((droneY - it.centerY).toDouble(), 2.0)).toFloat()
            it.alphaFactor = if (dist < 250f) 0.3f else 1.0f
        }

        if (currentLevel == 12) {
            updateLargeMeteor()
        }
        if (currentLevel == 14) {
            updateRollingRock()
        }

        checkCollisions()
    }

    private fun updateLargeMeteor() {
        if (isGoalReached || isExploding || isGameStarting) return
        
        val currentTime = System.currentTimeMillis()
        
        when (largeMeteorState) {
            MeteorState.IDLE -> {
                // 3~5초 간격으로 출현
                if (currentTime - lastLargeMeteorActionTime > 4000L) {
                    largeMeteorState = MeteorState.WARNING
                    largeMeteorWarningCount = 0
                    lastLargeMeteorActionTime = currentTime
                    // 상단(true) 또는 하단(false) 랜덤 결정
                    largeMeteorIsTop = Math.random() < 0.5
                }
            }
            MeteorState.WARNING -> {
                if (currentTime - lastLargeMeteorActionTime > 600L) {
                    largeMeteorWarningCount++
                    lastLargeMeteorActionTime = currentTime
                    
                    // [수정] 경고 시작 시점에 alert1을 딱 1번만 재생
                    if (largeMeteorWarningCount == 1) {
                        try {
                            MediaPlayer.create(context, R.raw.alert1).apply {
                                setOnCompletionListener { release() }
                                start()
                            }
                        } catch (e: Exception) {
                            Log.e("DroneGameView", "Error playing alert1 sound", e)
                        }
                    }

                    if (largeMeteorWarningCount >= 6) { // 3번 깜빡임 (On/Off)
                        largeMeteorState = MeteorState.ACTIVE
                        // 방향 결정
                        if (isPackageAttached) {
                            // 택배 획득 후: 왼쪽 -> 오른쪽
                            largeMeteorX = cameraX - 500f
                            largeMeteorVX = 35f
                        } else {
                            // 택배 획득 전: 오른쪽 -> 왼쪽
                            largeMeteorX = cameraX + screenWidth + 500f
                            largeMeteorVX = -35f
                        }
                        // 결정된 영역(상/하) 내에서 Y 위치 랜덤
                        largeMeteorY = if (largeMeteorIsTop) {
                            (screenHeight * 0.25f) + (Math.random() * 100 - 50).toFloat()
                        } else {
                            (screenHeight * 0.75f) + (Math.random() * 100 - 50).toFloat()
                        }
                        
                        // [추가] 대형 운석 실제로 날아올 때 alert2 재생
                        try {
                            MediaPlayer.create(context, R.raw.alert2).apply {
                                setOnCompletionListener { release() }
                                start()
                            }
                        } catch (e: Exception) {
                            Log.e("DroneGameView", "Error playing alert2 sound", e)
                        }
                    }
                }
            }
            MeteorState.ACTIVE -> {
                largeMeteorX += largeMeteorVX
                
                // 화면을 완전히 벗어나면 종료
                val isOut = if (largeMeteorVX > 0) {
                    largeMeteorX > cameraX + screenWidth + 800f
                } else {
                    largeMeteorX < cameraX - 800f
                }
                
                if (isOut) {
                    largeMeteorState = MeteorState.IDLE
                    lastLargeMeteorActionTime = currentTime
                }
                
                // 충돌 체크 (보호막 무시)
                val dist = sqrt((droneX - largeMeteorX) * (droneX - largeMeteorX) + (droneY + hoverY - largeMeteorY) * (droneY + hoverY - largeMeteorY))
                if (dist < screenHeight / 6f) { // 대형 운석 크기의 절반 정도
                    triggerExplosion()
                }
            }
        }
    }

    private fun updateRollingRock() {
        if (isGoalReached || isExploding || isGameStarting) return
        val tunnelStart = 1200f
        val tunnelEnd = worldWidth - 600f
        
        // 트리거 조건
        if (rollingRockState == MeteorState.IDLE && !isRollingRockTriggered) {
            val triggered = if (!isPackageAttached) {
                droneX > tunnelStart + 700f && droneX < tunnelStart + 1200f
            } else {
                droneX < tunnelEnd - 700f && droneX > tunnelEnd - 1200f
            }
            
            if (triggered) {
                rollingRockState = MeteorState.WARNING
                rollingRockWarningCount = 0
                lastRollingRockActionTime = System.currentTimeMillis()
                isRollingRockTriggered = true
            }
        }
        
        val currentTime = System.currentTimeMillis()
        when (rollingRockState) {
            MeteorState.WARNING -> {
                if (currentTime - lastRollingRockActionTime > 600L) {
                    rollingRockWarningCount++
                    lastRollingRockActionTime = currentTime
                    if (rollingRockWarningCount == 1) {
                         try { MediaPlayer.create(context, R.raw.alert1).apply { setOnCompletionListener { release() }; start() } } catch(e: Exception) {}
                    }
                    if (rollingRockWarningCount >= 6) {
                        rollingRockState = MeteorState.ACTIVE
                        rollingRockX = if (!isPackageAttached) tunnelStart - 400f else tunnelEnd + 400f
                        try { MediaPlayer.create(context, R.raw.alert2).apply { setOnCompletionListener { release() }; start() } } catch(e: Exception) {}
                    }
                }
            }
            MeteorState.ACTIVE -> {
                val speed = 10.5f // 15f -> 7.5f (50% 감속)
                if (!isPackageAttached) rollingRockX += speed else rollingRockX -= speed
                
                // 지그재그 경로 추적 (H 코스 로직과 동일)
                val freq = 0.5
                val amp = screenHeight * 0.22f
                val tunnelWidth = tunnelEnd - tunnelStart
                val segmentWidth = tunnelWidth / 40f
                val progress = (rollingRockX - tunnelStart) / segmentWidth
                rollingRockY = (sin(progress.toDouble() * freq) * amp + screenHeight / 2).toFloat()
                rollingRockAngle += 4f // 속도에 맞춰 회전 속도도 조절
                
                // 충돌 체크 (보호막 무시)
                val dist = sqrt((droneX - rollingRockX) * (droneX - rollingRockX) + (droneY + hoverY - rollingRockY) * (droneY + hoverY - rollingRockY))
                if (dist < screenHeight / 7f) triggerExplosion()
                
                // 화면을 완전히 벗어나면 (통로 끝까지 굴러가면) 리셋
                if (rollingRockX > worldWidth + 800f || rollingRockX < -800f) {
                    rollingRockState = MeteorState.IDLE
                }
            }
            else -> {}
        }
    }

    private fun generateRollingRockPath() {
        rollingRockPath.reset()
        val radius = screenHeight / 6f
        val points = 15
        for (i in 0 until points) {
            val angle = Math.toRadians(i * (360.0 / points))
            val r = radius * (0.85f + Math.random().toFloat() * 0.3f)
            val px = (Math.cos(angle) * r).toFloat()
            val py = (Math.sin(angle) * r).toFloat()
            if (i == 0) rollingRockPath.moveTo(px, py) else rollingRockPath.lineTo(px, py)
        }
        rollingRockPath.close()
    }

    private fun generateLargeMeteorPath() {
        largeMeteorPath.reset()
        val radius = screenHeight / 6f
        val points = 20
        for (i in 0 until points) {
            val angle = Math.toRadians(i * (360.0 / points))
            val r = radius * (0.8f + Math.random().toFloat() * 0.4f)
            val px = (Math.cos(angle) * r).toFloat()
            val py = (Math.sin(angle) * r).toFloat()
            if (i == 0) largeMeteorPath.moveTo(px, py) else largeMeteorPath.lineTo(px, py)
        }
        largeMeteorPath.close()
    }

    private fun updateExplosion() {
        for (i in particles.indices) {
            particles[i].x += particleVelocities[i].x
            particles[i].y += particleVelocities[i].y
            // 중력 효과 추가
            particleVelocities[i].y += 0.5f
        }
    }

    private fun checkCollisions() {
        if (isExploding || isFlipping) return // 플립 중 무적 판정

        // [수정] 보너스 스테이지 골인 판정 (링 통과)
        if (isBonusStage && !isGoalReached) {
            // 레벨 15는 유턴해서 돌아왔을 때만 골인 가능
            val canFinish = if (currentLevel == 15) userReturning else true
            
            if (canFinish && droneX > dropZone.left && droneX < dropZone.right &&
                droneY + hoverY > dropZone.top && droneY + hoverY < dropZone.bottom) {
                bonusWin = true
                gameOver(true)
                return
            }
        }
        
        // [수정] 충돌 히트박스 최적화: 드론 중심부만 체크하여 억울한 충돌 방지 (추가 축소)
        droneRect.set(droneX - 30f, droneY + hoverY - 15f, droneX + 30f, droneY + hoverY + 15f)
        packageRect.set(packageX - 18f, packageY - 18f, packageX + 18f, packageY + 18f)
        
        // 충돌 체크 범위 제한 (드론 주변 레이저만 확인)
        val colBuffer = 200f
        val colMinX = droneX - colBuffer
        val colMaxX = droneX + colBuffer

        // 1. 레이저 장애물 충돌
        synchronized(lasers) {
            for (laserPair in lasers) {
                val laser = laserPair.first
                // 화면 밖의 레이저는 무시
                if (laser.right < colMinX || laser.left > colMaxX) continue

                if (RectF.intersects(droneRect, laser)) { 
                    triggerExplosion()
                    return 
                }
                if (isPackageAttached && RectF.intersects(packageRect, laser)) {
                    respawnPackage()
                }
            }

            // 2. 바위 충돌 (11단계 이상)
            if (currentLevel >= 11) {
                for (rock in fallingRocks) {
                    val dxD = droneX - rock.pos.x; val dyD = (droneY + hoverY) - rock.pos.y
                    val dxP = packageX - rock.pos.x; val dyP = packageY - rock.pos.y
                    if (sqrt(dxD*dxD + dyD*dyD) < 60f) {
                        triggerExplosion()
                        return
                    }
                    if (isPackageAttached && sqrt(dxP*dxP + dyP*dyP) < 50f) {
                        respawnPackage()
                    }
                }
            }
        }

        // 레벨 16 이상 또는 레벨 8, 9: 움직이는 기둥 충돌 체크
        if (currentLevel >= 16 || currentLevel == 8 || currentLevel == 9) {
            for (pillar in movingPillars) {
                if (currentLevel == 8 || currentLevel == 9) {
                    val isTop = pillar.baseY == 0f
                    if (isTop) tempRect.set(pillar.x, 0f, pillar.x + pillar.w, pillar.currentY)
                    else tempRect.set(pillar.x, pillar.currentY, pillar.x + pillar.w, pillar.baseY)
                } else {
                    tempRect.set(pillar.x + pillar.offsetX, pillar.currentY, pillar.x + pillar.offsetX + pillar.w, pillar.baseY)
                }

                if (RectF.intersects(droneRect, tempRect)) {
                    triggerExplosion()
                    return
                }
                if (isPackageAttached && RectF.intersects(packageRect, tempRect)) {
                    respawnPackage()
                }
            }
        }

        // 3. 풍차 충돌 (16단계 이상)
        if (currentLevel >= 16) {
            val cx = worldWidth / 2f; val cy = screenHeight / 2f
            for (i in 0 until 2) { // 2개의 날개 (1자 형태)
                val angle = Math.toRadians((windmillAngle + i * 180).toDouble())
                val endX = cx + Math.cos(angle).toFloat() * 300f
                val endY = cy + Math.sin(angle).toFloat() * 300f
                if (distToSegment(droneX, droneY + hoverY, cx, cy, endX, endY) < 40f) {
                    triggerExplosion()
                    return
                }
                if (isPackageAttached && distToSegment(packageX, packageY, cx, cy, endX, endY) < 30f) {
                    respawnPackage()
                }
            }
        }

        // 4. 착륙장 옆면/바닥 충돌 체크 (보너스 스테이지 제외)
        if (!isBonusStage) {
            val droneBottom = droneY + hoverY + 35f
            if (RectF.intersects(droneRect, dropZone) || RectF.intersects(droneRect, chargingStation)) {
                // 배터리가 0이면 살짝 닿아도 폭발
                if (batteryLevel <= 0) {
                    triggerExplosion()
                    return
                }
                // 상단 표면에 안전하게 내려앉는 경우가 아니면 폭발
                val targetZone = if (RectF.intersects(droneRect, dropZone)) dropZone else chargingStation
                if (droneBottom > targetZone.top + 10f || Math.abs(droneVX) > 5f) {
                    triggerExplosion()
                    return
                }
            }
            val pBottom = packageY + packageSize / 2
            if (isPackageAttached && (RectF.intersects(packageRect, dropZone) || RectF.intersects(packageRect, chargingStation))) {
                val targetZone = if (RectF.intersects(packageRect, dropZone)) dropZone else chargingStation
                if (pBottom > targetZone.top + 10f || Math.abs(packageVX) > 5f) {
                    respawnPackage()
                }
            }
        }

        // [수정] 성공 조건 강화: 단순히 닿는 것이 아니라 착륙장 위에 안전하게 멈춰야 함
        if (isPackageAttached) {
            val packageBottom = packageY + packageSize / 2
            val isCentered = packageX > dropZone.left && packageX < dropZone.right
            val isOnSurface = Math.abs(packageBottom - dropZone.top) < 8f
            val isStable = Math.abs(packageVX) < 0.8f && Math.abs(packageVY) < 0.8f
            
            if (isCentered && isOnSurface && isStable) { 
                if (!isGoalReached) gameOver(true)
                return 
            }
        }
    }

    private fun playPickupSound() {
        try {
            // pickup.mp3 파일이 res/raw 폴더에 있어야 합니다.
            val resId = context.resources.getIdentifier("pickup", "raw", context.packageName)
            if (resId != 0) {
                MediaPlayer.create(context, resId).apply {
                    setOnCompletionListener { release() }
                    start()
                }
            }
        } catch (e: Exception) {
            Log.e("DroneGameView", "Error playing pickup sound", e)
        }
    }

    private fun playCrushSound() {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastCrushSoundTime < 100L) return
        lastCrushSoundTime = currentTime

        try {
            if (crushSoundResId == 0) {
                crushSoundResId = context.resources.getIdentifier("pop", "raw", context.packageName)
            }
            if (crushSoundResId != 0) {
                MediaPlayer.create(context, crushSoundResId).apply {
                    setOnCompletionListener { release() }
                    start()
                }
            }
        } catch (e: Exception) {
            Log.e("DroneGameView", "Error playing crush sound", e)
        }
    }

    private fun triggerMeteorSplash(x: Float, y: Float) {
        repeat(8) {
            val angle = Math.random() * Math.PI - Math.PI // 위쪽 방향(-180도 ~ 0도)
            val speed = Math.random() * 5 + 2
            fireworkParticles.add(
                FireworkParticle(
                    x, y,
                    (Math.cos(angle) * speed).toFloat(),
                    (Math.sin(angle) * speed).toFloat(),
                    colorMeteorTailEnd, 200
                )
            )
        }
    }

    private fun respawnPackage() {
        if (!isPackageAttached) return
        
        // 부딪히는 순간 기록 (보호막 유무와 상관없이 별 획득 불가)
        currentRunPackageDamaged = true
        
        // 택배 보호막 체크
        val currentTime = System.currentTimeMillis()
        if (currentPackageShields > 0) {
            if (currentTime - lastPackageDamageTime > 2000L) { // 2초 무적 시간
                currentPackageShields--
                lastPackageDamageTime = currentTime
                
                // 파괴 효과를 보여주고 드론 위치로 즉시 재생성(Snap)
                triggerPackageBreakEffect(packageX, packageY)
                packageX = droneX
                packageY = droneY + hoverY
                packageVX = droneVX
                packageVY = droneVY
            }
            return
        }

        // 파괴 효과 및 사운드 트리거
        triggerPackageBreakEffect(packageX, packageY)
        
        isPackageAttached = false
        // 원래 위치로 리셋 (맵 맨 끝 중앙)
        packageX = worldWidth - 200f
        packageY = screenHeight / 2f
        packageVX = 0f
        packageVY = 0f
    }

    private fun triggerWaterSplash(x: Float, y: Float) {
        if (Math.random() > 0.2) return // 너무 많이 생성되지 않게 조절
        repeat(3) {
            val vx = (Math.random() * 6 - 3).toFloat()
            val vy = -(Math.random() * 5 + 2).toFloat()
            waterParticles.add(WaterParticle(x, y, vx, vy, 200))
        }

        // [최적화] 물보라 효과음 쿨다운 적용 (매 프레임 MediaPlayer 생성 방지)
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastBubbleSoundTime > 300L) {
            try {
                val resId = context.resources.getIdentifier("bubble", "raw", context.packageName)
                if (resId != 0) {
                    MediaPlayer.create(context, resId).apply {
                        setOnCompletionListener { release() }
                        start()
                    }
                }
                lastBubbleSoundTime = currentTime
            } catch (e: Exception) {
                Log.e("DroneGameView", "Error playing bubble sound", e)
            }
        }
    }

    private fun triggerPackageBreakEffect(x: Float, y: Float) {
        repeat(15) {
            val angle = Math.random() * 2 * Math.PI
            val speed = Math.random() * 8 + 2
            packageParticles.add(
                PackageParticle(
                    x, y,
                    (Math.cos(angle) * speed).toFloat(),
                    (Math.sin(angle) * speed).toFloat(),
                    255
                )
            )
        }
        
        // 택배 파괴 효과음 (있는 경우 재생)
        try {
            val resId = context.resources.getIdentifier("package_break", "raw", context.packageName)
            if (resId != 0) {
                MediaPlayer.create(context, resId).apply {
                    setOnCompletionListener { release() }
                    start()
                }
            }
        } catch (e: Exception) {
            Log.e("DroneGameView", "Error playing package break sound", e)
        }
    }

    private fun triggerExplosion(force: Boolean = false) {
        if (isExploding || (!force && isFlipping)) return
        
        // 부딪히는 순간 기록 (보호막 유무와 상관없이 별 획득 불가)
        currentRunExploded = true
        
        // 드론 보호막 체크 (force=true면 무시, 대형 운석 충돌 시에도 무시됨)
        val currentTime = System.currentTimeMillis()
        if (!force && currentDroneShields > 0 && batteryLevel > 0 && !(currentLevel == 12 && largeMeteorState == MeteorState.ACTIVE)) {
            if (currentTime - lastDroneShieldTime > 2000L) { // 2초 무적 시간
                currentDroneShields--
                lastDroneShieldTime = currentTime
                
                // 튕겨나가는 효과 강화
                droneVX = -droneVX * 2.0f
                droneVY = -droneVY * 2.0f
                return
            } else {
                // 무적 시간 중이면 충돌 무시
                return
            }
        }

        isExploding = true

        // 충돌 효과음 재생
        try {
            MediaPlayer.create(context, R.raw.crash).apply {
                setOnCompletionListener { release() }
                start()
            }
        } catch (e: Exception) {
            Log.e("DroneGameView", "Error playing crash sound", e)
        }
        
        // 파편 초기화 (드론 위치 중심)
        for (i in particles.indices) {
            particles[i].set(droneX, droneY + hoverY)
            particleVelocities[i].x = (Math.random() * 20 - 10).toFloat()
            particleVelocities[i].y = (Math.random() * 20 - 10).toFloat()
        }

        // 효과음 볼륨 조절 (엔진음 즉시 중지)
        targetVolume = 0f
        currentVolume = 0f
        
        explosionTime = System.currentTimeMillis()
    }

    private fun distToSegment(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val l2 = (x1-x2)*(x1-x2) + (y1-y2)*(y1-y2)
        if (l2 == 0f) return sqrt((px-x1)*(px-x1) + (py-y1)*(py-y1))
        var t = ((px - x1) * (x2 - x1) + (py - y1) * (y2 - y1)) / l2
        t = Math.max(0f, Math.min(1f, t))
        return sqrt((px - (x1 + t * (x2 - x1))) * (px - (x1 + t * (x2 - x1))) + 
                    (py - (y1 + t * (y2 - y1))) * (py - (y1 + t * (y2 - y1))))
    }

    private fun gameOver(win: Boolean) {
        if (!win) {
            // 패배 시 즉시 폭발 (보호막 무시)
            triggerExplosion(force = true)
            return
        }
        
        // 별점 계산 및 저장
        if (isBonusStage) {
            levelStars[currentLevel][0] = 1 // 보너스 클리어 기록
            // 보너스 스테이지는 추가 별 로직 생략 가능
        } else {
            levelStars[currentLevel][0] = 1 // 클리어 별
            if (!currentRunExploded) levelStars[currentLevel][1] = 1
            if (!currentRunPackageDamaged) levelStars[currentLevel][2] = 1
            if (!currentRunUsedCharge) levelStars[currentLevel][3] = 1
        }
        saveStars(currentLevel)
        
        // 튜토리얼 완료 처리
        if (currentTutorialStep == TutorialStep.DELIVER_PACKAGE) {
            currentTutorialStep = TutorialStep.COMPLETED
        }
        
        isGoalReached = true
        briefingStartTime = System.currentTimeMillis()
        
        // 성공 폭죽 발사
        triggerCelebration()
        
        // 오디오 즉시 중지 (드론 엔진음)
        targetFrequency = 50f
        currentFrequency = 50f
        targetVolume = 0f
        currentVolume = 0f
    }

    private fun addAlphabetObstacles(letter: Char, themeIndex: Int) {
        val tunnelStart = 1200f
        val tunnelEnd = worldWidth - 600f
        val tunnelWidth = tunnelEnd - tunnelStart
        val centerY = screenHeight / 2f
        
        // 드론과 택배 상자가 통과할 수 있는 충분한 최소 폭 보장 (약 180f)
        val gap = 180f 

        tunnelPathTop.reset()
        tunnelPathBottom.reset()
        tunnelPathInternal.reset()

        when (letter) {
            'A' -> {
                // [수정] 보이지 않는 벽 제거 및 점점 좁아지다 수직 벽이 나타나는 구조로 변경
                val narrowEnd = tunnelStart + tunnelWidth * 0.6f
                val startGap = 350f
                val endGap = 150f
                
                // 1. 상단 외벽
                tunnelPathTop.moveTo(tunnelStart, 0f)
                tunnelPathTop.lineTo(tunnelStart, centerY - startGap)
                tunnelPathTop.lineTo(narrowEnd, centerY - endGap)
                tunnelPathTop.lineTo(tunnelEnd, centerY - endGap)
                tunnelPathTop.lineTo(tunnelEnd, 0f)
                tunnelPathTop.close()
                
                // 2. 하단 외벽
                tunnelPathBottom.moveTo(tunnelStart, screenHeight.toFloat())
                tunnelPathBottom.lineTo(tunnelStart, centerY + startGap)
                tunnelPathBottom.lineTo(narrowEnd, centerY + endGap)
                tunnelPathBottom.lineTo(tunnelEnd, centerY + endGap)
                tunnelPathBottom.lineTo(tunnelEnd, screenHeight.toFloat())
                tunnelPathBottom.close()
                
                // 3. 통로를 완전히 가로막는 수직 벽 (플립360 무적 타임으로만 통과 가능)
                // [수정] 물리 박스 뿐만 아니라 시각적 Path에도 추가하여 보이지 않는 벽 현상 해결
                val wallX = narrowEnd + 400f
                val wallW = 40f
                val wallRect = RectF(wallX, centerY - endGap, wallX + wallW, centerY + endGap)
                lasers.add(Pair(wallRect, themeIndex))
                tunnelPathInternal.addRect(wallRect, Path.Direction.CW) // 시각적 렌더링에 추가
                
                // 충돌 판정용 데이터 (사선 및 직선 구간 채우기)
                addDiagonalCollisions(tunnelStart, centerY - startGap, narrowEnd, centerY - endGap, 0f, true, themeIndex)
                addDiagonalCollisions(narrowEnd, centerY - endGap, tunnelEnd, centerY - endGap, 0f, true, themeIndex)
                
                addDiagonalCollisions(tunnelStart, centerY + startGap, narrowEnd, centerY + endGap, screenHeight.toFloat(), false, themeIndex)
                addDiagonalCollisions(narrowEnd, centerY + endGap, tunnelEnd, centerY + endGap, screenHeight.toFloat(), false, themeIndex)
            }
            'B' -> {
                // 레벨 8 (Alphabet 'B' 위치): 압착기 코스 (전용 수직 벽만 추가)
                val wallX = 1300f + 4225f + 150f
                val wallW = 42f 
                val wallRect = RectF(wallX, 0f, wallX + wallW, screenHeight.toFloat())
                lasers.add(Pair(wallRect, themeIndex))
                tunnelPathInternal.addRect(wallRect, Path.Direction.CW)
            }
            'C' -> {
                // 레벨 9: 트리플 압착기 코스 (추가적인 알파벳 장애물 없음)
            }
            'H' -> {
                // 레벨 14: 고난도 지그재그 터널 + 거대 바위 추격 코스
                val count = 40
                val segmentWidth = tunnelWidth / count
                val gapY = 200f // 기존 165f에서 약 20% 넓게 수정 (난이도 조정)
                
                tunnelPathTop.moveTo(tunnelStart, 0f)
                tunnelPathBottom.moveTo(tunnelStart, screenHeight.toFloat())
                
                for (i in 0..count) {
                    val x = tunnelStart + i * segmentWidth
                    val freq = 0.5
                    val amp = screenHeight * 0.22f
                    val currCenterY = (sin(i.toDouble() * freq) * amp + screenHeight / 2).toFloat()
                    
                    // [추가] 위쪽 대피소 구간 (바위가 아래로 지나갈 수 있도록 천장이 높아짐)
                    val isShelter = (i in 12..16 || i in 28..32)
                    val activeGapY = if (isShelter) gapY + 150f else gapY
                    
                    if (i == 0) {
                        tunnelPathTop.lineTo(x, currCenterY - activeGapY)
                        tunnelPathBottom.lineTo(x, currCenterY + gapY)
                    } else {
                        // 이전 포인트의 대피소 여부 확인하여 매끄럽게 연결
                        val prevIsShelter = ((i-1) in 12..16 || (i-1) in 28..32)
                        val prevActiveGapY = if (prevIsShelter) gapY + 150f else gapY
                        
                        tunnelPathTop.lineTo(x, currCenterY - activeGapY)
                        tunnelPathBottom.lineTo(x, currCenterY + gapY)
                        
                        // 충돌 판정용 사선 레이저 (상/하)
                        val prevX = x - segmentWidth
                        val prevCenterY = (sin((i-1).toDouble() * freq) * amp + screenHeight / 2).toFloat()
                        addDiagonalCollisions(prevX, prevCenterY - prevActiveGapY, x, currCenterY - activeGapY, 0f, true, themeIndex)
                        addDiagonalCollisions(prevX, prevCenterY + gapY, x, currCenterY + gapY, screenHeight.toFloat(), false, themeIndex)
                    }
                }
                tunnelPathTop.lineTo(tunnelEnd, 0f); tunnelPathTop.close()
                tunnelPathBottom.lineTo(tunnelEnd, screenHeight.toFloat()); tunnelPathBottom.close()
            }
            else -> {
                // 기본 통로
                tunnelPathTop.moveTo(tunnelStart, 0f)
                tunnelPathTop.lineTo(tunnelStart, centerY - gap)
                tunnelPathTop.lineTo(tunnelEnd, centerY - gap)
                tunnelPathTop.lineTo(tunnelEnd, 0f)
                tunnelPathTop.close()
                
                tunnelPathBottom.moveTo(tunnelStart, screenHeight.toFloat())
                tunnelPathBottom.lineTo(tunnelStart, centerY + gap)
                tunnelPathBottom.lineTo(tunnelEnd, centerY + gap)
                tunnelPathBottom.lineTo(tunnelEnd, screenHeight.toFloat())
                tunnelPathBottom.close()
                
                addDiagonalCollisions(tunnelStart, centerY - gap, tunnelEnd, centerY - gap, 0f, true, themeIndex)
                addDiagonalCollisions(tunnelStart, centerY + gap, tunnelEnd, centerY + gap, screenHeight.toFloat(), false, themeIndex)
            }
        }
    }

    private fun addDiagonalCollisions(x1: Float, y1: Float, x2: Float, y2: Float, limitY: Float, isTop: Boolean, themeIndex: Int) {
        val steps = 50
        val dx = (x2 - x1) / steps
        val dy = (y2 - y1) / steps
        for (i in 0 until steps) {
            val currX = x1 + i * dx
            val currY = y1 + i * dy
            // [수정] 충돌 박스 간 미세한 틈을 없애기 위해 너비를 dx + 1f로 설정
            // 또한 시각적 라인보다 안쪽으로 5px 버퍼를 주어 억울한 충돌 방지
            if (isTop) {
                lasers.add(Pair(RectF(currX, limitY, currX + dx + 1f, currY - 5f), themeIndex))
            } else {
                lasers.add(Pair(RectF(currX, currY + 5f, currX + dx + 1f, limitY), themeIndex))
            }
        }
    }

    private fun addTriangleCollisions(startX: Float, baseY: Float, endX: Float, height: Float, themeIndex: Int) {
        val steps = 40
        val dx = (endX - startX) / steps
        val midX = startX + (endX - startX) / 2f
        for (i in 0 until steps) {
            val currX = startX + i * dx
            // 피크(뾰족한 중앙 부분)까지의 거리에 따른 높이 계산 (완벽한 삼각형 형태)
            val distToMid = Math.abs(currX + dx/2f - midX)
            val halfWidth = (endX - startX) / 2f
            val progress = 1f - (distToMid / halfWidth)
            val currH = height * progress.coerceIn(0f, 1f)
            
            if (currH > 2f) {
                // 뾰족한 상단부 충돌 박스 생성 (baseY에서 위로 솟은 형태)
                lasers.add(Pair(RectF(currX, baseY - currH, currX + dx + 1f, baseY), themeIndex))
            }
        }
    }

    private fun triggerCelebration() {
        fireworkParticles.clear() // 기존 입자 제거하여 오버헤드 방지
        repeat(8) { // 8발의 폭죽
            val startX = cameraX + (Math.random() * screenWidth).toFloat()
            val startY = (Math.random() * screenHeight * 0.8f).toFloat()
            val theme = neonThemes[(Math.random() * neonThemes.size).toInt()]
            val color = theme.midColor
            
            repeat(40) {
                val angle = Math.random() * 2 * Math.PI
                val speed = Math.random() * 12 + 4
                fireworkParticles.add(
                    FireworkParticle(
                        startX, startY,
                        (Math.cos(angle) * speed).toFloat(),
                        (Math.sin(angle) * speed).toFloat(),
                        color, 255
                    )
                )
            }
        }
    }

    private fun draw() {
        if (holder.surface.isValid) {
            val canvas = holder.lockCanvas() ?: return
            try {
                // 배경 초기화
                canvas.drawColor(Color.BLACK)

                if (isLevelSelectShowing) {
                    drawLevelSelect(canvas)
                    drawSettingsButton(canvas)
                    drawShopButton(canvas)
                    return
                }

                // 배경 그리기 (패럴랙스 효과)
                drawBackground(canvas)

                canvas.save()
                canvas.translate(-cameraX, 0f) // 월드 좌표계로 변환 (스크롤 적용)

                // --- 레이저 렌더링 (다채로운 색상 적용) ---
                // [최적화] 화면 영역으로 클리핑하여 불필요한 영역의 블러 연산 방지
                canvas.save()
                canvas.clipRect(cameraX, 0f, cameraX + screenWidth, screenHeight.toFloat())

                synchronized(lasers) {
                    if (lasers.isNotEmpty()) {
                        val themeIndex = lasers[0].second
                        val theme = if (themeIndex in neonThemes.indices) neonThemes[themeIndex] else neonThemes[0]
                        
                        val glowAlpha = (30 + (glowPulse * 40)).toInt()
                        val viewL = cameraX - 100f
                        val viewR = cameraX + screenWidth + 100f

                        // 레벨 3~29는 커스텀 Path 터널 그리기
                        if (currentLevel in 3..29) {
                            if (isBonusStage) {
                                // 보너스 스테이지 전용 Path 렌더링
                                val themeIndexT = lasers[0].second
                                val themeT = if (themeIndexT in neonThemes.indices) neonThemes[themeIndexT] else neonThemes[0]
                                val glowAlphaT = (30 + (glowPulse * 40)).toInt()

                                fun drawBonusNeonPath(p: Path, theme: NeonTheme, widthScale: Float = 1f) {
                                    tunnelEdgePaint.color = theme.glowColor
                                    tunnelEdgePaint.alpha = glowAlphaT
                                    // [수정] 원래의 두꺼운 두께로 원복 (40f -> 80f)
                                    tunnelEdgePaint.strokeWidth = 80f * widthScale
                                    canvas.drawPath(p, tunnelEdgePaint)
                                    tunnelEdgePaint.color = theme.midColor
                                    tunnelEdgePaint.alpha = 255
                                    // 15f -> 30f
                                    tunnelEdgePaint.strokeWidth = 30f * widthScale
                                    canvas.drawPath(p, tunnelEdgePaint)
                                    tunnelEdgePaint.color = theme.coreColor
                                    // 4f -> 8f
                                    tunnelEdgePaint.strokeWidth = 8f * widthScale
                                    canvas.drawPath(p, tunnelEdgePaint)
                                }

                                if (currentLevel != 15) {
                                    canvas.drawPath(bonusPathUserTop, groundPaint)
                                    canvas.drawPath(bonusPathUserBottom, groundPaint)
                                    canvas.drawPath(bonusPathCpuTop, groundPaint)
                                    canvas.drawPath(bonusPathCpuBottom, groundPaint)
                                }

                                // 상단 유저는 현재 레벨 테마 사용
                                drawBonusNeonPath(bonusPathUserTop, themeT)
                                drawBonusNeonPath(bonusPathUserBottom, themeT)
                                
                                // 하단 CPU는 다른 테마(다음 테마) 사용
                                val cpuTheme = neonThemes[(themeIndexT + 1) % neonThemes.size]
                                drawBonusNeonPath(bonusPathCpuTop, cpuTheme)
                                drawBonusNeonPath(bonusPathCpuBottom, cpuTheme)
                            } else {
                                canvas.drawPath(tunnelPathTop, groundPaint)
                                canvas.drawPath(tunnelPathBottom, groundPaint)
                                canvas.drawPath(tunnelPathInternal, groundPaint)
                                
                                // --- 터널 경계선 네온 사인 효과 추가 ---
                                val themeIndexT = lasers[0].second
                                val themeT = if (themeIndexT in neonThemes.indices) neonThemes[themeIndexT] else neonThemes[0]
                                val glowAlphaT = (30 + (glowPulse * 40)).toInt()

                                fun drawNeonPath(p: Path, widthScale: Float = 1f) {
                                    // 1. Glow
                                    tunnelEdgePaint.color = themeT.glowColor
                                    tunnelEdgePaint.alpha = glowAlphaT
                                    tunnelEdgePaint.strokeWidth = 40f * widthScale
                                    canvas.drawPath(p, tunnelEdgePaint)
                                    // 2. Mid
                                    tunnelEdgePaint.color = themeT.midColor
                                    tunnelEdgePaint.alpha = 255
                                    tunnelEdgePaint.strokeWidth = 15f * widthScale
                                    canvas.drawPath(p, tunnelEdgePaint)
                                    // 3. Core
                                    tunnelEdgePaint.color = themeT.coreColor
                                    tunnelEdgePaint.strokeWidth = 4f * widthScale
                                    canvas.drawPath(p, tunnelEdgePaint)
                                }

                                drawNeonPath(tunnelPathTop)
                                drawNeonPath(tunnelPathBottom)
                                drawNeonPath(tunnelPathInternal, 0.8f) // 내부 구조는 약간 가늘게
                            }
                        } else {
                            // 일반 레벨은 막대 형태 레이저 그리기
                            for (laserPair in lasers) {
                                val rect = laserPair.first
                                if (rect.right < viewL || rect.left > viewR) continue

                                // 1. 넓은 광원
                                laserGlowPaint.color = theme.glowColor
                                laserGlowPaint.alpha = glowAlpha
                                canvas.drawRect(rect, laserGlowPaint)
                                
                                // 2. 중간 광원
                                laserMidPaint.color = theme.midColor
                                canvas.drawRect(rect, laserMidPaint)
                                
                                // 3. 흰색 코어
                                laserCorePaint.color = theme.coreColor
                                canvas.drawRect(rect, laserCorePaint)

                                // [디버그 전용] 실제 충돌 판정 영역 시각화 (반투명 빨간색)
                                // paint.color = Color.argb(100, 255, 0, 0)
                                // canvas.drawRect(rect, paint)
                            }
                        }
                    }
                }
                canvas.restore()

                // --- 월드 좌표계 객체들 (이륙장, 충전소, 택배) ---
                // 줄 및 드롭존
                drawDropZone(canvas)
                
                if (!isBonusStage) {
                    drawChargingStation(canvas)
                    
                    if (isPackageAttached) {
                        paint.color = Color.GRAY; canvas.drawLine(droneX, droneY, packageX, packageY, paint)
                    }
                    // 택배 그리기 (무적 시간 동안 깜빡임 효과)
                    val isPackageInvincible = System.currentTimeMillis() - lastPackageDamageTime < 2000L
                    if (!isPackageInvincible || (System.currentTimeMillis() / 100) % 2 == 0L) {
                        canvas.drawRect(packageX - 20, packageY - 20, packageX + 20, packageY + 20, packagePaint)
                    }

                    // 택배 보호막 효과
                    if (currentPackageShields > 0) {
                        shieldPaint.color = Color.YELLOW
                        shieldPaint.alpha = (100 + glowPulse * 120).toInt()
                        canvas.drawCircle(packageX, packageY, 45f, shieldPaint)
                        shieldPaint.alpha /= 3
                        shieldPaint.strokeWidth = 12f
                        canvas.drawCircle(packageX, packageY, 45f, shieldPaint)
                        shieldPaint.strokeWidth = 5f
                    }

                    // 택배 파편 그리기
                    for (p in packageParticles) {
                        packageParticlePaint.alpha = p.alpha
                        canvas.drawRect(p.x - 5f, p.y - 5f, p.x + 5f, p.y + 5f, packageParticlePaint)
                    }
                }

                // 물보라 그리기
                for (p in waterParticles) {
                    waterPaint.alpha = p.alpha
                    canvas.drawCircle(p.x, p.y, 6f, waterPaint)
                }

                // --- 2.5D 드론 렌더링 ---
                if (isExploding) {
                    drawExplosion(canvas)
                } else {
                    drawDrone(canvas)
                }

                // --- 보너스 스테이지 전용: CPU 렌더링 ---
                if (isBonusStage) {
                    // --- CPU 잔상 그리기 ---
                    val trailColor = when (currentLevel) {
                        5 -> Color.parseColor("#88FF0000") // 레드
                        10 -> Color.parseColor("#88FF5722") // 오렌지
                        15 -> Color.parseColor("#889C27B0") // 퍼플
                        20 -> Color.parseColor("#883F51B5") // 인디고
                        25 -> Color.parseColor("#88009688") // 청록
                        else -> Color.parseColor("#88212121") // 블랙
                    }
                    for (trail in cpuTrails) {
                        trailPaint.color = trailColor
                        trailPaint.alpha = trail.alpha
                        canvas.save()
                        canvas.translate(trail.x, trail.y)
                        bodyRect.set(-40f, -10f, 40f, 10f)
                        canvas.drawRoundRect(bodyRect, 10f, 10f, trailPaint)
                        canvas.restore()
                    }
                    
                    // 2. CPU 드론 그리기 (레벨별 강화된 디자인 및 색상)
                    canvas.save()
                    canvas.translate(cpuX, cpuY)
                    
                    // 레벨별 CPU 테마 설정
                    val (bodyColor, wingColor, detailColor, bodyShape) = when (currentLevel) {
                        5 -> listOf(Color.RED, Color.WHITE, Color.YELLOW, 0)      // 기본형
                        10 -> listOf(Color.parseColor("#FF5722"), Color.LTGRAY, Color.WHITE, 1) // 오렌지 강화형
                        15 -> listOf(Color.parseColor("#9C27B0"), Color.CYAN, Color.GREEN, 2)   // 퍼플 고속형
                        20 -> listOf(Color.parseColor("#3F51B5"), Color.YELLOW, Color.RED, 1)   // 블루 중장갑형
                        25 -> listOf(Color.parseColor("#009688"), Color.MAGENTA, Color.WHITE, 2)// 청록 에어로형
                        else -> listOf(Color.parseColor("#212121"), Color.RED, Color.CYAN, 3)   // 블랙 고스트 (Lv.30+)
                    }

                    cpuPaint.style = Paint.Style.FILL
                    cpuPaint.color = bodyColor as Int
                    
                    // 몸체 디자인 (bodyShape에 따라 다름)
                    when (bodyShape as Int) {
                        1 -> { // 날렵한 화살표형
                            laserPath.reset()
                            laserPath.moveTo(50f, 0f)
                            laserPath.lineTo(-30f, -25f)
                            laserPath.lineTo(-15f, 0f)
                            laserPath.lineTo(-30f, 25f)
                            laserPath.close()
                            canvas.drawPath(laserPath, cpuPaint)
                        }
                        2 -> { // 육각형 고성능형
                            laserPath.reset()
                            laserPath.moveTo(40f, -15f); laserPath.lineTo(40f, 15f)
                            laserPath.lineTo(0f, 30f); laserPath.lineTo(-40f, 15f)
                            laserPath.lineTo(-40f, -15f); laserPath.lineTo(0f, -30f)
                            laserPath.close()
                            canvas.drawPath(laserPath, cpuPaint)
                        }
                        3 -> { // 최첨단 스텔스형 (Lv.30)
                            laserPath.reset()
                            laserPath.moveTo(60f, 0f); laserPath.lineTo(-40f, -35f)
                            laserPath.lineTo(-20f, 0f); laserPath.lineTo(-40f, 35f)
                            laserPath.close()
                            canvas.drawPath(laserPath, cpuPaint)
                            // 스텔스 발광 라인
                            cpuPaint.style = Paint.Style.STROKE
                            cpuPaint.strokeWidth = 3f
                            cpuPaint.color = detailColor as Int
                            canvas.drawPath(laserPath, cpuPaint)
                        }
                        else -> { // 기본 둥근 사각형
                            bodyRect.set(-40f, -10f, 40f, 10f)
                            canvas.drawRoundRect(bodyRect, 10f, 10f, cpuPaint)
                        }
                    }

                    // 프로펠러 및 디테일 (wingColor 사용)
                    cpuPaint.style = Paint.Style.STROKE
                    cpuPaint.strokeWidth = 4f
                    cpuPaint.color = wingColor as Int
                    
                    // [수정] CPU 드론도 프로펠러 회전 효과 추가
                    val pOffH = 45f
                    val pOffV = 15f
                    drawPropeller(canvas, -pOffH, -pOffV)
                    drawPropeller(canvas, pOffH, -pOffV)
                    drawPropeller(canvas, -pOffH, pOffV)
                    drawPropeller(canvas, pOffH, pOffV)

                    canvas.restore()
                }

                // 레벨 16 이상 또는 레벨 8, 9: 움직이는 기둥 그리기
                if (currentLevel >= 16 || currentLevel == 8 || currentLevel == 9) {
                    val themeIndexP = (currentLevel - 1) % neonThemes.size
                    val themeP = neonThemes[themeIndexP]
                    
                    pillarPaint.style = Paint.Style.FILL
                    for (pillar in movingPillars) {
                        val isTop = pillar.baseY == 0f
                        if (currentLevel == 8 || currentLevel == 9) {
                            if (isTop) tempRect.set(pillar.x, 0f, pillar.x + pillar.w, pillar.currentY)
                            else tempRect.set(pillar.x, pillar.currentY, pillar.x + pillar.w, pillar.baseY)
                        } else {
                            tempRect.set(pillar.x + pillar.offsetX, pillar.currentY, pillar.x + pillar.offsetX + pillar.w, pillar.baseY)
                        }
                        
                        // 1. 베이스 채우기
                        pillarPaint.style = Paint.Style.FILL
                        pillarPaint.color = Color.DKGRAY
                        canvas.drawRect(tempRect, pillarPaint)
                        
                        // 2. 네온 효과 (Stroke들을 한 번에 처리하지 못하므로 순차 호출하되 중복 설정 최소화)
                        pillarPaint.style = Paint.Style.STROKE

                        pillarPaint.strokeWidth = 10f
                        pillarPaint.color = themeP.glowColor
                        canvas.drawRect(tempRect, pillarPaint)
                        
                        pillarPaint.strokeWidth = 4f
                        pillarPaint.color = themeP.midColor
                        canvas.drawRect(tempRect, pillarPaint)
                        
                        pillarPaint.color = Color.WHITE
                        pillarPaint.strokeWidth = 2f
                        canvas.drawRect(tempRect, pillarPaint)
                    }
                }

                // --- 11단계 이상: 네온 별똥별 그리기 ---
                if (currentLevel >= 11) {
                    synchronized(lasers) { // 리스트 동기화 공유
                        val viewL = cameraX - 50f
                        val viewR = cameraX + screenWidth + 50f
                        for (rock in fallingRocks) {
                            if (rock.pos.x < viewL || rock.pos.x > viewR) continue

                            // 1. 별똥별 꼬리 (대각선 트레일)
                            canvas.save()
                            // 개별 별똥별의 속도(vx)에 따라 꼬리 회전 각도 결정
                            val rotationAngle = if (rock.vx > 0) -26f else 26f
                            canvas.rotate(rotationAngle, rock.pos.x, rock.pos.y)
                            paint.style = Paint.Style.FILL
                            paint.color = colorMeteorTailMid
                            canvas.drawRect(rock.pos.x - 3f, rock.pos.y - 120f, rock.pos.x + 3f, rock.pos.y, paint)
                            canvas.restore()

                            // 2. 별똥별 핵 (네온 옐로우 별모양)
                            starPaint.color = colorMeteorTailEnd
                            starPaint.style = Paint.Style.FILL
                            drawStar(canvas, rock.pos.x, rock.pos.y, 15f, starPaint)
                            
                            // 3. 내부 코어 (화이트)
                            paint.color = Color.WHITE
                            canvas.drawCircle(rock.pos.x, rock.pos.y, 6f, paint)
                        }
                    }
                }

                // --- 16단계 이상: 풍차 그리기 ---
                if (currentLevel >= 16) {
                    // [수정] 풍차 위치를 맵 중간쯤 월드 좌표에 배치
                    val cx = worldWidth / 2f; val cy = screenHeight / 2f
                    canvas.save()
                    canvas.rotate(windmillAngle, cx, cy)
                    paint.strokeWidth = 15f
                    paint.style = Paint.Style.STROKE
                    for (i in 0 until 2) { // 2개의 날개 (1자 형태)
                        val angleW = Math.toRadians((i * 180).toDouble())
                        val endX = cx + Math.cos(angleW).toFloat() * 300f
                        val endY = cy + Math.sin(angleW).toFloat() * 300f
                        // 풍차 날개 (네온 핑크)
                        paint.color = neonPink
                        canvas.drawLine(cx, cy, endX, endY, paint)
                    }
                    canvas.drawCircle(cx, cy, 20f, paint) // 중심축
                    canvas.restore()
                }

                canvas.restore() // 월드 좌표계 종료 (cameraX 변환 종료)

                // 드론 바람 효과 (스크린 좌표계에서 드론 뒤에 그림)
                for (i in windTrails.indices) {
                    windPaint.alpha = windTrailAlpha[i]
                    // 드론 속도 방향의 반대로 바람 선 그리기
                    canvas.drawLine(
                        windTrails[i].x - cameraX, windTrails[i].y,
                        windTrails[i].x - cameraX - droneVX * 2f, windTrails[i].y - droneVY * 2f,
                        windPaint
                    )
                }

                // --- 드론 몸체 잔상 그리기 (월드 좌표계 내에서 드론 뒤에 렌더링) ---
                canvas.save()
                canvas.translate(-cameraX, 0f)
                for (trail in droneTrails) {
                    trailPaint.color = colorTrailCyan
                    trailPaint.alpha = trail.alpha
                    
                    canvas.save()
                    canvas.translate(trail.x, trail.y)
                    canvas.rotate(trail.tilt)
                    // 몸체 형태의 잔상
                    bodyRect.set(-40f, -10f, 40f, 10f)
                    canvas.drawRoundRect(bodyRect, 10f, 10f, trailPaint)
                    canvas.restore()
                }
                canvas.restore()

                // UI는 스크린 좌표계에 고정 (조이스틱 및 배터리)
                if (!isGyroEnabled) {
                    leftJoystick?.draw(canvas)
                    rightJoystick?.draw(canvas)
                }
                drawBatteryGauge(canvas)
                
                // --- 미니맵 (상단 중앙으로 이동) ---
                if (isBonusStage) {
                    val mapMargin = 300f
                    val mapW = screenWidth - mapMargin * 2
                    val mapX = mapMargin
                    val mapY = 60f
                    
                    // 맵 베이스 라인 (상단 버튼들과 겹치지 않게 뒤에 그림)
                    paint.color = Color.WHITE
                    paint.strokeWidth = 2f
                    canvas.drawLine(mapX, mapY, mapX + mapW, mapY, paint)
                    
                    // 출발/도착 마커 표시 (세로선)
                    paint.strokeWidth = 4f
                    canvas.drawLine(mapX, mapY - 10f, mapX, mapY + 10f, paint)
                    canvas.drawLine(mapX + mapW, mapY - 10f, mapX + mapW, mapY + 10f, paint)
                    
                    // 드론 위치 표시 (비율 계산)
                    val userProgress = (droneX / worldWidth).coerceIn(0f, 1f)
                    val cpuProgress = (cpuX / worldWidth).coerceIn(0f, 1f)
                    
                    val isBlinkOn = (System.currentTimeMillis() / 250) % 2 == 0L
                    
                    // 유저 점 (시안)
                    paint.color = Color.CYAN
                    paint.alpha = if (isBlinkOn) 255 else 100
                    canvas.drawCircle(mapX + mapW * userProgress, mapY, 12f, paint)
                    
                    // CPU 점 (레드)
                    paint.color = Color.RED
                    paint.alpha = if (isBlinkOn) 255 else 100
                    canvas.drawCircle(mapX + mapW * cpuProgress, mapY, 12f, paint)
                    paint.alpha = 255 // 알파 복구
                }
                
                // 가속 버튼 그리기
                drawBoostButton(canvas)

                // 상단 버튼들 (설정, 상점)
                drawSettingsButton(canvas)
                drawShopButton(canvas)
                
                // 레벨 표시 (상점 아이콘 왼쪽)
                paint.color = Color.WHITE
                paint.textSize = 40f
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText("${context.getString(R.string.level)} $currentLevel", shopButtonRect.left - 20f, shopButtonRect.centerY() + 15f, paint)
                
        // 폭죽 그리기
        if (fireworkParticles.isNotEmpty()) {
            canvas.save()
            canvas.translate(-cameraX, 0f)
            for (p in fireworkParticles) {
                fireworkPaint.color = p.color
                fireworkPaint.alpha = p.alpha
                // 그림자 효과를 제거하여 성능 최적화 (대신 입자 크기를 약간 조절 가능)
                canvas.drawCircle(p.x, p.y, 6f, fireworkPaint)
            }
            canvas.restore()
        }
                
                // 튜토리얼 표시
                drawTutorial(canvas)
                
                // 이동 가이드 화살표 표시
                drawMovementGuide(canvas)
                
                // 골인 팝업 (LED 스타일)
                drawGoalPopup(canvas)
                
                // 실패 팝업
                drawFailPopup(canvas)
                
                // 보호막 상태 표시
                drawShieldStatus(canvas)
                
                // 대형 운석 경고 및 렌더링
                if (currentLevel == 12) {
                    drawLargeMeteor(canvas)
                }
                
                // 거대 바위 경고 및 렌더링 (레벨 14)
                if (currentLevel == 14) {
                    drawRollingRock(canvas)
                }
                
                // 시작 카운트다운 표시
                drawStartCountdown(canvas)

            } catch (e: Exception) {
                Log.e("DroneGameView", "Draw error", e)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }

    private fun drawDropZone(canvas: Canvas) {
        if (isBonusStage) {
            // --- 보너스 스테이지: 원형 네온 링 골인지점 (유저 + CPU) ---
            val themeIndex = (currentLevel - 1) % neonThemes.size
            val theme = neonThemes[themeIndex]
            val cx = dropZone.centerX()
            val radius = dropZone.height() / 2f
            
            // 1. 유저 골인 링 (상단)
            val cyUser = dropZone.centerY()
            drawNeonRing(canvas, cx, cyUser, radius, theme)
            
            // 2. CPU 골인 링 (하단) - 유저 링과 동일한 X축 위치
            // [수정] 레벨 15에서는 CPU 출발점에 골인 표시 삭제
            if (currentLevel != 15) {
                val cyCpu = screenHeight - cyUser
                val cpuTheme = neonThemes[(themeIndex + 1) % neonThemes.size]
                drawNeonRing(canvas, cx, cyCpu, radius, cpuTheme)
            }
            
            // "GOAL" 텍스트
            paint.style = Paint.Style.FILL
            paint.textSize = 40f
            paint.textAlign = Paint.Align.CENTER
            paint.color = Color.WHITE
            canvas.drawText("GOAL", cx, cyUser - radius - 20f, paint)
            if (currentLevel != 15) {
                val cyCpu = screenHeight - cyUser
                canvas.drawText("GOAL", cx, cyCpu - radius - 20f, paint)
            }
            return
        }

        // 착륙장 베이스 (어두운 회색판)
        dropZonePaint.color = colorDropZoneBase
        dropZonePaint.style = Paint.Style.FILL
        canvas.drawRoundRect(dropZone, 15f, 15f, dropZonePaint)
        
        // 외곽선 효과
        dropZonePaint.color = Color.GREEN
        dropZonePaint.style = Paint.Style.STROKE
        dropZonePaint.strokeWidth = 3f
        canvas.drawRoundRect(dropZone, 15f, 15f, dropZonePaint)

        // --- 4점 점멸 네온사인 효과 ---
        val blinkAlpha = (100 + Math.sin(System.currentTimeMillis() * 0.005) * 155).toInt().coerceIn(50, 255)
        paint.style = Paint.Style.FILL
        paint.color = Color.GREEN
        paint.alpha = blinkAlpha
        
        val dotRadius = 8f
        val offset = 20f
        val spacing = (dropZone.width() - offset * 2) / 3f
        for (i in 0 until 4) {
            canvas.drawCircle(dropZone.left + offset + i * spacing, dropZone.top + 10f, dotRadius, paint)
        }
        paint.alpha = 255

        // 중앙 'H' 마크
        paint.color = Color.WHITE
        paint.strokeWidth = 8f
        paint.style = Paint.Style.STROKE
        val cx = dropZone.centerX()
        val cy = dropZone.centerY()
        val size = 40f
        canvas.drawLine(cx - size, cy - size, cx - size, cy + size, paint) // |
        canvas.drawLine(cx + size, cy - size, cx + size, cy + size, paint) // |
        canvas.drawLine(cx - size, cy, cx + size, cy, paint)               // -
    }

    private fun drawChargingStation(canvas: Canvas) {
        if (isBonusStage) return // 보너스 스테이지에서는 충전소 그리지 않음

        // 충전소 베이스
        dropZonePaint.color = colorDropZoneBase
        dropZonePaint.style = Paint.Style.FILL
        canvas.drawRoundRect(chargingStation, 15f, 15f, dropZonePaint)
        
        // 외곽선 효과
        dropZonePaint.color = Color.parseColor("#FFC107")
        dropZonePaint.style = Paint.Style.STROKE
        dropZonePaint.strokeWidth = 3f
        canvas.drawRoundRect(chargingStation, 15f, 15f, dropZonePaint)

        // --- 4점 점멸 네온사인 효과 (오렌지/옐로우) ---
        val blinkAlpha = (100 + Math.sin(System.currentTimeMillis() * 0.005 + Math.PI) * 155).toInt().coerceIn(50, 255)
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#FFC107")
        paint.alpha = blinkAlpha
        
        val dotRadius = 8f
        val offset = 20f
        val spacing = (chargingStation.width() - offset * 2) / 3f
        for (i in 0 until 4) {
            canvas.drawCircle(chargingStation.left + offset + i * spacing, chargingStation.top + 10f, dotRadius, paint)
        }
        paint.alpha = 255

        // 중앙 번개 마크 (Charging Icon)
        paint.color = Color.WHITE
        paint.strokeWidth = 5f
        paint.style = Paint.Style.FILL
        val cx = chargingStation.centerX()
        val cy = chargingStation.centerY()
        
        laserPath.reset()
        laserPath.moveTo(cx + 10f, cy - 40f)
        laserPath.lineTo(cx - 20f, cy + 10f)
        laserPath.lineTo(cx + 5f, cy + 10f)
        laserPath.lineTo(cx - 10f, cy + 40f)
        laserPath.lineTo(cx + 20f, cy - 10f)
        laserPath.lineTo(cx - 5f, cy - 10f)
        laserPath.close()
        canvas.drawPath(laserPath, paint)
        
        paint.style = Paint.Style.FILL
        paint.textSize = 30f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(context.getString(R.string.charge), cx, chargingStation.top - 20f, paint)
    }

    private fun drawLevelSelect(canvas: Canvas) {
        // --- 튜토리얼 배경화면 스타일 적용 (어두운 배경) ---
        canvas.drawColor(Color.parseColor("#121212"))
        
        // --- 배경 그리드 추가 (메뉴에도 적용) ---
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.parseColor("#1AFFFFFF")
        val gridSize = 150f
        var gy = 0f
        while (gy < screenHeight + menuScrollY + 500f) {
            canvas.drawLine(0f, gy - menuScrollY, screenWidth.toFloat(), gy - menuScrollY, paint)
            gy += gridSize
        }
        var gx = 0f
        while (gx < screenWidth) {
            canvas.drawLine(gx, 0f, gx, screenHeight.toFloat(), paint)
            gx += gridSize
        }

        canvas.save()
        canvas.translate(0f, -menuScrollY)

        val margin = 80f // 여백 약간 축소
        val cols = 5 
        val spacingX = (screenWidth - margin * 2) / cols
        // [수정] 선 간격(spacingY)을 조절하고, 박스 크기(boxW, boxH)를 5열에 맞춰 확대
        val spacingY = (screenHeight - 100f) / 3.0f 
        val boxW = 240f // 5열에 맞춰 추가 확대
        val boxH = 190f // 5열에 맞춰 추가 확대

        // 레벨 배치 데이터 생성 (1~30레벨, 5단위는 보너스 스테이지로 취급)
        data class LevelItem(val level: Int)
        val items = mutableListOf<LevelItem>()
        for (i in 1..30) {
            items.add(LevelItem(i))
        }

        // --- 레벨 박스 간 네온 사인 연결선 및 흐름 효과 ---
        val flowTime = (System.currentTimeMillis() % 2000L) / 2000f // 2초 주기 흐름 효과
        for (i in 0 until items.size - 1) {
            val r1 = i / cols
            val c1_raw = i % cols
            val c1 = if (r1 % 2 == 0) c1_raw else (cols - 1 - c1_raw)
            val r2 = (i + 1) / cols
            val c2_raw = (i + 1) % cols
            val c2 = if (r2 % 2 == 0) c2_raw else (cols - 1 - c2_raw)
            
            val x1 = margin + c1 * spacingX + spacingX/2
            val y1 = 250f + r1 * spacingY + spacingY/2
            val x2 = margin + c2 * spacingX + spacingX/2
            val y2 = 250f + r2 * spacingY + spacingY/2
            
            // 1. 네온 Glow (넓고 투명한 배경)
            connectionPaint.strokeWidth = 25f
            connectionPaint.color = Color.parseColor("#44FFEB3B") // 네온 옐로우 Glow
            canvas.drawLine(x1, y1, x2, y2, connectionPaint)
            
            // 2. 네온 메인 라인
            connectionPaint.strokeWidth = 8f
            connectionPaint.color = Color.parseColor("#FFFFEB3B")
            canvas.drawLine(x1, y1, x2, y2, connectionPaint)
            
            // 3. 방향 흐름 효과 (이동하는 빛의 점)
            val flowX = x1 + (x2 - x1) * flowTime
            val flowY = y1 + (y2 - y1) * flowTime
            
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            // 흐름 점에 Glow 추가
            paint.setShadowLayer(20f, 0f, 0f, Color.WHITE)
            canvas.drawCircle(flowX, flowY, 10f, paint)
            paint.clearShadowLayer()
        }

        for (i in items.indices) {
            val item = items[i]
            val row = i / cols
            val col_raw = i % cols
            val col = if (row % 2 == 0) col_raw else (cols - 1 - col_raw)
            
            val cx = margin + col * spacingX + spacingX/2
            val cy = 250f + row * spacingY + spacingY/2
            
            val isBonus = item.level % 5 == 0
            val rect = levelRects[item.level].apply { set(cx - boxW/2, cy - boxH/2, cx + boxW/2, cy + boxH/2) }
            
            // --- 이미지 스타일의 커스텀 박스 그리기 (모서리 깎인 디자인) ---
            val path = Path()
            val cut = 40f
            path.moveTo(rect.left + cut, rect.top)
            path.lineTo(rect.right, rect.top)
            path.lineTo(rect.right, rect.bottom - cut)
            path.lineTo(rect.right - cut, rect.bottom)
            path.lineTo(rect.left, rect.bottom)
            path.lineTo(rect.left, rect.top + cut)
            path.close()

            // 1. 네온 외곽선 효과
            val themeColor = when {
                isBonus -> Color.parseColor("#F50057") // Pink
                item.level % 3 == 0 -> Color.parseColor("#FFC107") // Yellow
                else -> Color.parseColor("#00E5FF") // Cyan
            }
            
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 15f
            paint.color = themeColor
            paint.alpha = 60
            canvas.drawPath(path, paint)
            
            paint.strokeWidth = 5f
            paint.alpha = 255
            canvas.drawPath(path, paint)

            // 2. 내부 배경
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#CC1A1A1A")
            canvas.drawPath(path, paint)

            // 레벨 번호
            paint.color = themeColor
            paint.textSize = 80f
            paint.isFakeBoldText = true
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText("${item.level}", cx, cy + 10f, paint)
            paint.isFakeBoldText = false
            
            // 별 표시 (이미지와 같이 아래쪽에 배치)
            val starsToDraw = if (isBonus) 2 else 4
            val starSpacing = 40f
            for (s in 0 until starsToDraw) {
                val sx = cx + (s - (starsToDraw - 1) / 2f) * starSpacing
                val sy = rect.bottom - 45f 
                
                if (levelStars[item.level][s] == 1) {
                    starPaint.color = Color.YELLOW
                    starPaint.style = Paint.Style.FILL
                } else {
                    starPaint.color = Color.parseColor("#44FFFFFF")
                    starPaint.style = Paint.Style.STROKE
                    starPaint.strokeWidth = 2f
                }
                drawStar(canvas, sx, sy, 12f, starPaint)
            }
        }
        canvas.restore()
        
        // 상단 타이틀 추가
        paint.color = Color.parseColor("#00E5FF")
        paint.textSize = 50f
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(context.getString(R.string.level_select_title), screenWidth - 50f, 80f, paint)
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        val path = Path()
        val outerRadius = radius
        val innerRadius = radius / 2.5f
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outerRadius else innerRadius
            val angle = Math.toRadians(i * 36.0 - 90)
            val x = (cx + Math.cos(angle) * r).toFloat()
            val y = (cy + Math.sin(angle) * r).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun triggerChargingEffect(x: Float, y: Float) {
        // 간단한 전기 스파크 효과 (기존 fireworkParticles 재활용)
        if (Math.random() < 0.2) { // 매 프레임 생성하면 너무 많으므로 확률적 생성
            val vx = (Math.random() * 8 - 4).toFloat()
            val vy = -(Math.random() * 10 + 5).toFloat()
            fireworkParticles.add(FireworkParticle(x, y, vx, vy, Color.parseColor("#FFEB3B"), 200))
        }
    }

    private fun drawDrone(canvas: Canvas) {
        canvas.save()
        canvas.translate(droneX, droneY + hoverY)

        // 드론 보호막 효과 (드론 뒤에 렌더링)
        if (currentDroneShields > 0) {
            shieldPaint.color = Color.CYAN
            shieldPaint.alpha = (100 + glowPulse * 120).toInt()
            canvas.drawCircle(0f, 0f, 85f, shieldPaint)
            shieldPaint.alpha /= 3
            shieldPaint.strokeWidth = 15f
            canvas.drawCircle(0f, 0f, 85f, shieldPaint)
            shieldPaint.strokeWidth = 5f
        }

        // 이동 속도에 따른 기울기 및 원근감 계산 (2.5D 효과)
        // 플립 중에는 별도의 회전 애니메이션 적용
        val tiltX = if (isFlipping) {
            val direction = if (isPackageAttached) -1f else 1f
            flipProgress * 360f * direction
        } else {
            (droneVX * 2f).coerceIn(-30f, 30f) // 좌우 이동시 기울기
        }

        // 플립 중 특수 모션 효과: 스케일 애니메이션 및 에너지 링
        if (isFlipping) {
            val scale = 1f + Math.sin(flipProgress.toDouble() * Math.PI).toFloat() * 0.4f
            canvas.scale(scale, scale)
            
            // 확산되는 에너지 링 (네온 시안)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 8f
            paint.color = Color.CYAN
            paint.alpha = (255 * (1f - flipProgress)).toInt()
            canvas.drawCircle(0f, 0f, 120f * flipProgress, paint)
        }

        val perspectiveY = (Math.abs(droneVY) * 0.5f).coerceIn(0.1f, 1.0f) // 상하 이동시 프로펠러 펼쳐짐
        
        // 드론 몸체 (무적 시간 동안 깜빡임 효과)
        val isInvincible = System.currentTimeMillis() - lastDroneShieldTime < 2000L
        if (!isInvincible || (System.currentTimeMillis() / 100) % 2 == 0L) {
            canvas.rotate(tiltX)
            bodyRect.set(-40f, -10f, 40f, 10f) // [최적화] 객체 재사용
            canvas.drawRoundRect(bodyRect, 10f, 10f, droneBodyPaint)
            
            // 4개의 프로펠러 위치 계산
            val propOffsetH = 50f
            val propOffsetV = 15f * perspectiveY

            // [최적화] 배열 및 PointF 생성 방지를 위해 직접 좌표 지정
            drawPropeller(canvas, -propOffsetH, -propOffsetV)
            drawPropeller(canvas, propOffsetH, -propOffsetV)
            drawPropeller(canvas, -propOffsetH, propOffsetV)
            drawPropeller(canvas, propOffsetH, propOffsetV)
        }

        canvas.restore()
    }

    private fun drawPropeller(canvas: Canvas, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(propAngle)
        canvas.drawLine(-20f, 0f, 20f, 0f, propPaint)
        canvas.restore()
    }

    private fun drawExplosion(canvas: Canvas) {
        for (i in particles.indices) {
            val p = particles[i]
            canvas.drawCircle(p.x, p.y, 8f, particlePaint)
        }
    }

    private fun drawBatteryGauge(canvas: Canvas) {
        val margin = 50f
        val gaugeWidth = 40f
        val gaugeHeight = 300f
        val gap = 15f
        
        // --- 메인 배터리 게이지 (기본 100%) ---
        val mainRight = screenWidth - margin
        val mainLeft = mainRight - gaugeWidth
        val bottom = screenHeight / 2f + gaugeHeight / 2f
        val top = bottom - gaugeHeight

        batteryFrameRect.set(mainLeft, top, mainRight, bottom)
        canvas.drawRoundRect(batteryFrameRect, 5f, 5f, batteryFramePaint)

        // 메인 배터리 잔량 계산
        val mainLevel = batteryLevel.coerceIn(0f, 100f)
        when {
            mainLevel >= 70f -> batteryGaugePaint.color = Color.GREEN
            mainLevel >= 40f -> batteryGaugePaint.color = Color.YELLOW
            else -> batteryGaugePaint.color = Color.RED
        }

        val mainFillHeight = (mainLevel / 100f) * (gaugeHeight - 10f)
        batteryFillRect.set(mainLeft + 5f, bottom - 5f - mainFillHeight, mainRight - 5f, bottom - 5f)
        canvas.drawRect(batteryFillRect, batteryGaugePaint)
        
        batteryFillRect.set(mainLeft + 10f, top - 15f, mainRight - 10f, top)
        canvas.drawRect(batteryFillRect, batteryFramePaint)

        // --- 보조 배터리 게이지 (업그레이드 분량) ---
        if (maxBattery > 100f) {
            val subRight = mainLeft - gap
            val subLeft = subRight - (gaugeWidth * 0.7f) // 보조 배터리는 약간 얇게
            
            batteryFrameRect.set(subLeft, top, subRight, bottom)
            canvas.drawRoundRect(batteryFrameRect, 5f, 5f, batteryFramePaint)
            
            val subMax = maxBattery - 100f
            val subLevel = (batteryLevel - 100f).coerceIn(0f, subMax)
            
            // 보조 배터리는 보라색 또는 파란색 계열로 차별화
            batteryGaugePaint.color = Color.parseColor("#D500F9") // Purple
            
            val subFillHeight = (subLevel / subMax) * (gaugeHeight - 10f)
            batteryFillRect.set(subLeft + 5f, bottom - 5f - subFillHeight, subRight - 5f, bottom - 5f)
            canvas.drawRect(batteryFillRect, batteryGaugePaint)
            
            // 보조 배터리 텍스트 (작게)
            paint.color = Color.parseColor("#D500F9")
            paint.textSize = 20f
            canvas.drawText(context.getString(R.string.battery_ext), (subLeft + subRight) / 2f, top - 25f, paint)
        }

        // 전체 퍼센트 표시
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL
        paint.textSize = 30f
        paint.textAlign = Paint.Align.CENTER
        val totalPercent = (batteryLevel / maxBattery * 100).toInt()
        canvas.drawText("$totalPercent%", (mainLeft + mainRight) / 2f, bottom + 40f, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        performClick()
        val action = event.actionMasked
        val pointerIndex = event.actionIndex
        val x = event.getX(pointerIndex)
        val y = event.getY(pointerIndex)

        if (isLevelSelectShowing && action == MotionEvent.ACTION_DOWN) {
            lastTouchY = y
            isScrolling = false
            return true
        }

        if (isLevelSelectShowing && action == MotionEvent.ACTION_MOVE) {
            val dy = lastTouchY - y
            if (Math.abs(dy) > 10f) {
                isScrolling = true
                
                // [수정] 스크롤 범위 동적 계산 (레벨 30이 보일 때 멈춤, 하단 여유 공간 +150f 추가)
                val sY = (screenHeight - 100f) / 3.0f // spacingY
                val rows = 6 // 30레벨 / 5열
                val contentHeight = 250f + (rows - 1) * sY + 190f / 2f + 300f // 150f -> 300f로 하단 여백 확대
                val maxScroll = (contentHeight - screenHeight).coerceAtLeast(0f)
                
                menuScrollY = (menuScrollY + dy).coerceIn(0f, maxScroll)
                lastTouchY = y
            }
            return true
        }

        if (isLevelSelectShowing && action == MotionEvent.ACTION_UP) {
            if (!isScrolling) {
                val worldY = y + menuScrollY
                // 레벨 체크 (5단위는 자동으로 보너스 스테이지로 초기화됨)
                for (i in 1..30) {
                    if (levelRects[i].contains(x, worldY)) {
                        currentLevel = i
                        initLevel()
                        startAudio()
                        return true
                    }
                }
                if (settingsButtonRect.contains(x, y)) {
                    openSettingsDialog()
                    return true
                }
                if (shopButtonRect.contains(x, y)) {
                    openShopDialog()
                    return true
                }
            }
            return true
        }

        if (isGameStarting) return true // 카운트다운 중 터치 무시

        if (isFailPopupShowing && action == MotionEvent.ACTION_DOWN) {
            if (retryRect.contains(x, y)) {
                initLevel()
                return true
            }
            if (levelSelectRect.contains(x, y)) {
                showLevelSelection()
                return true
            }
            return true
        }

        if (isGoalReached && action == MotionEvent.ACTION_DOWN) {
            if (nextLevelRect.contains(x, y)) {
                if (currentLevel < 10) currentLevel++
                initLevel()
                return true
            }
            if (levelSelectRect.contains(x, y)) {
                showLevelSelection()
                return true
            }
            return true
        }

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (boostButtonRect.contains(x, y)) {
                    isBoostActive = !isBoostActive // 토글 방식으로 변경
                } else if (settingsButtonRect.contains(x, y)) {
                    openSettingsDialog()
                } else if (shopButtonRect.contains(x, y)) {
                    openShopDialog()
                } else if (flipButtonRect.contains(x, y)) {
                    val currentTime = System.currentTimeMillis()
                    if (!isFlipping && !isFalling && !isExploding && (currentTime - lastFlipTime >= flipCooldownMillis)) {
                        isFlipping = true
                        flipProgress = 0f
                        flipBaseX = droneX
                        flipBaseY = droneY
                        lastFlipTime = currentTime
                    }
                } else if (!isGyroEnabled && x < screenWidth * 0.4f) { 
                    leftJoystick?.isPressed = true 
                } else if (!isGyroEnabled && x > screenWidth * 0.6f) { 
                    rightJoystick?.isPressed = true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val mx = event.getX(i); val my = event.getY(i)
                    if (boostButtonRect.contains(mx, my)) {
                        // 버튼 영역 내에서의 이동은 무시 (토글이므로)
                    } else if (!isGyroEnabled && mx < screenWidth / 2) {
                        leftJoystick?.update(mx, my)
                    } else if (!isGyroEnabled) {
                        rightJoystick?.update(mx, my)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (boostButtonRect.contains(x, y)) {
                    // 토글이므로 UP에서 해제하지 않음
                } else if (x < screenWidth / 2) {
                    leftJoystick?.reset()
                } else {
                    rightJoystick?.reset()
                }
            }
        }
        return true
    }

    private fun drawBoostButton(canvas: Canvas) {
        val buttonPaint = if (isBoostActive) boostPaint else paint.apply { color = Color.parseColor("#22FFFFFF"); style = Paint.Style.FILL }
        canvas.drawRoundRect(boostButtonRect, 20f, 20f, buttonPaint)
        canvas.drawRoundRect(boostButtonRect, 20f, 20f, boostStrokePaint)
        
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL
        paint.textSize = 35f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("BOOST", boostButtonRect.centerX(), boostButtonRect.centerY() + 12f, paint)

        // FLIP 버튼 그리기
        val currentTime = System.currentTimeMillis()
        val cooldownProgress = ((currentTime - lastFlipTime).toFloat() / flipCooldownMillis).coerceIn(0f, 1f)
        
        val fButtonPaint = if (isFlipping) flipPaint else paint.apply { color = Color.parseColor("#22FFFFFF"); style = Paint.Style.FILL }
        canvas.drawRoundRect(flipButtonRect, 20f, 20f, fButtonPaint)
        
        // 쿨타임 게이지 표시 (버튼 하단에 붉은색 바)
        if (cooldownProgress < 1f) {
            paint.color = Color.parseColor("#88FF0000") // 반투명 레드
            tempRect.set(flipButtonRect.left, flipButtonRect.bottom - 10f, flipButtonRect.left + (flipButtonRect.width() * cooldownProgress), flipButtonRect.bottom)
            canvas.drawRect(tempRect, paint)
        }

        canvas.drawRoundRect(flipButtonRect, 20f, 20f, boostStrokePaint) // 테두리 재사용
        
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL
        canvas.drawText("FLIP 360", flipButtonRect.centerX(), flipButtonRect.centerY() + 12f, paint)
    }

    private fun drawMovementGuide(canvas: Canvas) {
        if (isGoalReached || isExploding || isFalling) return

        val margin = 80f
        val arrowLength = 100f
        val isPackageVisible = packageX > cameraX && packageX < cameraX + screenWidth
        val isDropZoneVisible = dropZone.right > cameraX && dropZone.left < cameraX + screenWidth

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 12f
        paint.color = Color.parseColor("#FFEB3B") // 밝은 네온 옐로우
        paint.alpha = 255

        // 애니메이션 기반 오프셋 계산 (0.0 ~ 1.0)
        val animOffset = guideAnimTime * arrowLength

        if (!isPackageAttached) {
            // 1. PICKUP 가이드 (우측 상단, 왼쪽에서 오른쪽으로 흐름)
            if (!isPackageVisible) {
                val startX = screenWidth - margin - arrowLength
                val cy = margin + 50f
                
                // 전체 화살표가 함께 이동 (머리 + 꼬리)
                val curX = startX + animOffset
                canvas.drawLine(curX, cy, curX + 60f, cy, paint) // 몸체
                canvas.drawLine(curX + 60f, cy, curX + 35f, cy - 25f, paint) // 머리 상단
                canvas.drawLine(curX + 60f, cy, curX + 35f, cy + 25f, paint) // 머리 하단
                
                paint.style = Paint.Style.FILL
                paint.textSize = 35f
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText("PICKUP >>", screenWidth - margin - 10f, cy + 80f, paint)
            }
        } else {
            // 2. DELIVER 가이드 (좌측 상단, 오른쪽에서 왼쪽으로 흐름)
            if (!isDropZoneVisible) {
                val startX = margin + arrowLength
                val cy = margin + 50f
                
                // 전체 화살표가 함께 이동
                val curX = startX - animOffset
                canvas.drawLine(curX, cy, curX - 60f, cy, paint) // 몸체
                canvas.drawLine(curX - 60f, cy, curX - 35f, cy - 25f, paint) // 머리 상단
                canvas.drawLine(curX - 60f, cy, curX - 35f, cy + 25f, paint) // 머리 하단

                paint.style = Paint.Style.FILL
                paint.textSize = 35f
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText("<< DELIVER", margin + 10f, cy + 80f, paint)
            }
        }
    }

    private fun drawTutorial(canvas: Canvas) {
        if (currentTutorialStep == TutorialStep.NONE || currentTutorialStep == TutorialStep.COMPLETED) return

        if (showGoodMessage) {
            paint.textAlign = Paint.Align.CENTER
            paint.color = Color.GREEN
            paint.textSize = 80f
            canvas.drawText(context.getString(R.string.good), screenWidth / 2f, screenHeight / 2f, paint)
            return
        }

        val msg = when (currentTutorialStep) {
            TutorialStep.MOVE_UP -> context.getString(R.string.tut_move_up)
            TutorialStep.MOVE_DOWN -> context.getString(R.string.tut_move_down)
            TutorialStep.MOVE_RIGHT -> context.getString(R.string.tut_move_right)
            TutorialStep.MOVE_LEFT -> context.getString(R.string.tut_move_left)
            TutorialStep.BOOST_ON -> context.getString(R.string.tut_boost_on)
            TutorialStep.BOOST_OFF -> context.getString(R.string.tut_boost_off)
            TutorialStep.FLIP_360 -> context.getString(R.string.tut_flip)
            TutorialStep.EXPLAIN_BATTERY -> context.getString(R.string.tut_battery)
            TutorialStep.EXPLAIN_CHARGE -> context.getString(R.string.tut_charge)
            TutorialStep.PICKUP_PACKAGE -> context.getString(R.string.tut_pickup)
            TutorialStep.DELIVER_PACKAGE -> context.getString(R.string.tut_deliver)
            TutorialStep.EXPLAIN_METEOR -> context.getString(R.string.tut_meteor)
            TutorialStep.EXPLAIN_OBSTACLE -> context.getString(R.string.tut_obstacle_warn)
            else -> ""
        }

        var tx: Float
        var ty: Float
        var isWorldCoord = false

        when (currentTutorialStep) {
            TutorialStep.MOVE_UP, TutorialStep.MOVE_DOWN -> {
                tx = rightJoystick?.centerX ?: (screenWidth - 250f)
                ty = rightJoystick?.centerY ?: (screenHeight - 250f)
            }
            TutorialStep.MOVE_RIGHT, TutorialStep.MOVE_LEFT -> {
                tx = leftJoystick?.centerX ?: 250f
                ty = leftJoystick?.centerY ?: (screenHeight - 250f)
            }
            TutorialStep.BOOST_ON, TutorialStep.BOOST_OFF -> {
                tx = boostButtonRect.centerX(); ty = boostButtonRect.centerY()
            }
            TutorialStep.FLIP_360 -> {
                tx = flipButtonRect.centerX(); ty = flipButtonRect.centerY()
            }
            TutorialStep.EXPLAIN_BATTERY -> {
                tx = screenWidth - 70f; ty = screenHeight / 2f
            }
            TutorialStep.EXPLAIN_CHARGE -> {
                tx = worldWidth / 2f; ty = screenHeight - 100f
                isWorldCoord = true
            }
            TutorialStep.PICKUP_PACKAGE -> {
                tx = packageX; ty = packageY
                isWorldCoord = true
            }
            TutorialStep.DELIVER_PACKAGE -> {
                tx = dropZone.centerX(); ty = dropZone.centerY()
                isWorldCoord = true
            }
            TutorialStep.EXPLAIN_METEOR -> {
                tx = screenWidth / 2f; ty = 200f
            }
            TutorialStep.EXPLAIN_OBSTACLE -> {
                tx = screenWidth / 2f; ty = 200f
            }
            else -> { tx = screenWidth / 2f; ty = screenHeight / 2f }
        }

        // 월드 좌표인 경우 스크린 좌표로 변환 (카메라 오프셋 적용)
        if (isWorldCoord) {
            tx -= cameraX
        }

        drawBalloon(canvas, msg, tx, ty)
        drawArrow(canvas, tx, ty)
    }

    private fun drawBalloon(canvas: Canvas, text: String, tx: Float, ty: Float) {
        paint.textSize = 35f
        paint.textAlign = Paint.Align.CENTER
        val textWidth = paint.measureText(text)
        val padding = 30f
        val bw = textWidth + padding * 2
        val bh = 80f
        
        // 풍선 위치 (대상 위쪽)
        val bx = tx.coerceIn(bw/2 + 20f, screenWidth - bw/2 - 20f)
        val by = ty - 180f
        
        tempRect.set(bx - bw/2, by - bh/2, bx + bw/2, by + bh/2)
        
        // 풍선 배경 (반투명 어두운 색)
        paint.color = Color.argb(200, 0, 0, 0)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(tempRect, 20f, 20f, paint)
        
        // --- 네온사인 번쩍번쩍 효과 추가 ---
        val neonColor = Color.CYAN
        val pulseAlpha = (155 + glowPulse * 100).toInt() // 155~255 사이에서 번쩍임
        
        // 1. 외부 Glow
        paint.color = neonColor
        paint.alpha = (pulseAlpha * 0.4f).toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 15f
        canvas.drawRoundRect(tempRect, 20f, 20f, paint)
        
        // 2. 메인 네온 테두리
        paint.alpha = pulseAlpha
        paint.strokeWidth = 5f
        canvas.drawRoundRect(tempRect, 20f, 20f, paint)
        
        // 3. 내부 밝은 코어
        paint.color = Color.WHITE
        paint.strokeWidth = 2f
        canvas.drawRoundRect(tempRect, 20f, 20f, paint)
        
        // 텍스트 (텍스트에도 살짝 그림자 효과)
        paint.style = Paint.Style.FILL
        paint.setShadowLayer(10f, 0f, 0f, neonColor)
        canvas.drawText(text, bx, by + 12f, paint)
        paint.clearShadowLayer()
        
        // 풍선 꼬리 (삼각형) [최적화] Path 재사용
        paint.color = Color.WHITE // 꼬리는 깔끔하게 화이트 코어로 마무리
        laserPath.reset() 
        laserPath.moveTo(tx - 15f, by + bh/2)
        laserPath.lineTo(tx + 15f, by + bh/2)
        laserPath.lineTo(tx, by + bh/2 + 20f)
        laserPath.close()
        canvas.drawPath(laserPath, paint)
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float) {
        tutorialArrowAlpha += 8 * tutorialArrowDir
        if (tutorialArrowAlpha > 255 || tutorialArrowAlpha < 50) tutorialArrowDir *= -1
        tutorialArrowAlpha = tutorialArrowAlpha.coerceIn(50, 255)
        
        paint.color = Color.YELLOW
        paint.alpha = tutorialArrowAlpha
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 12f
        
        canvas.save()
        canvas.translate(cx, cy)
        when (currentTutorialStep) {
            TutorialStep.MOVE_UP -> canvas.rotate(-90f)
            TutorialStep.MOVE_DOWN -> canvas.rotate(90f)
            TutorialStep.MOVE_RIGHT -> canvas.rotate(0f)
            TutorialStep.MOVE_LEFT -> canvas.rotate(180f)
            TutorialStep.BOOST_ON, TutorialStep.BOOST_OFF, TutorialStep.FLIP_360, 
            TutorialStep.EXPLAIN_BATTERY, TutorialStep.EXPLAIN_CHARGE, TutorialStep.PICKUP_PACKAGE, TutorialStep.DELIVER_PACKAGE, TutorialStep.EXPLAIN_METEOR -> {
                canvas.restore()
                paint.alpha = 255
                paint.style = Paint.Style.FILL
                return
            }
            else -> {}
        }
        
        canvas.drawLine(60f, 0f, 160f, 0f, paint)
        canvas.drawLine(160f, 0f, 130f, -30f, paint)
        canvas.drawLine(160f, 0f, 130f, 30f, paint)
        canvas.restore()
        paint.alpha = 255
        paint.style = Paint.Style.FILL
    }

    private fun drawGoalPopup(canvas: Canvas) {
        if (!isGoalReached) return
        
        val centerX = screenWidth / 2f
        val centerY = screenHeight / 2f
        val pWidth = 1000f // 20% 이상 확대 (기존 800)
        val pHeight = 750f // 팝업 높이 상향 (버튼 겹침 방지)
        
        goalPopupRect.set(centerX - pWidth/2, centerY - pHeight/2, centerX + pWidth/2, centerY + pHeight/2)
        val elapsedTime = System.currentTimeMillis() - briefingStartTime
        
        // 배경 (어두운 투명)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(240, 10, 10, 10)
        canvas.drawRoundRect(goalPopupRect, 40f, 40f, paint)
        
        // 네온 테두리
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        paint.color = colorGoalNeonCyan
        canvas.drawRoundRect(goalPopupRect, 40f, 40f, paint)
        
        // SUCCESS 텍스트 (깜빡임 효과)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 100f // 텍스트 크기도 소폭 상향
        paint.color = if ((elapsedTime / 500) % 2 == 0L) Color.WHITE else colorGoalNeonCyan
        canvas.drawText(context.getString(R.string.success), centerX, goalPopupRect.top + 120f, paint)
        
        // 브리핑 항목 및 별 그리기
        val startY = goalPopupRect.top + 240f
        val itemHeight = 90f // 간격 소폭 상향
        val briefingDelay = 800L // 각 항목별 등장 간격
        
        val briefLabels = if (isBonusStage) listOf(R.string.brief_clear, R.string.brief_no_kill) else listOf(R.string.brief_clear, R.string.brief_no_kill, R.string.brief_no_damage, R.string.brief_no_charge)
        val briefConditions = if (isBonusStage) listOf(true, !currentRunExploded) else listOf(true, !currentRunExploded, !currentRunPackageDamaged, !currentRunUsedCharge)
        
        for (i in briefLabels.indices) {
            val itemStartTime = (i + 1) * briefingDelay
            if (elapsedTime > itemStartTime) {
                val alpha = ((elapsedTime - itemStartTime).toFloat() / 500f).coerceIn(0f, 1f)
                
                // 항목 텍스트
                paint.textSize = 45f // 텍스트 크기 상향
                paint.style = Paint.Style.FILL
                paint.textAlign = Paint.Align.LEFT
                paint.color = Color.WHITE
                paint.alpha = (alpha * 255).toInt()
                canvas.drawText(context.getString(briefLabels[i]), centerX - 300f, startY + i * itemHeight, paint)
                
                // 별 그리기
                val starX = centerX + 250f
                val starYPos = startY + i * itemHeight - 15f
                
                if (briefConditions[i]) {
                    // 성공했을 때: 노란색 별 (애니메이션 효과)
                    starPaint.color = Color.YELLOW
                    starPaint.style = Paint.Style.FILL
                    val starScale = 1.0f + 0.2f * sin((elapsedTime - itemStartTime).toDouble() * 0.01).toFloat()
                    drawStar(canvas, starX, starYPos, 22f * starScale, starPaint)
                } else {
                    // 실패했을 때: 붉은색 X 또는 투명 별
                    starPaint.color = Color.parseColor("#44FF0000")
                    starPaint.style = Paint.Style.STROKE
                    starPaint.strokeWidth = 4f
                    canvas.drawLine(starX - 18f, starYPos - 18f, starX + 18f, starYPos + 18f, starPaint)
                    canvas.drawLine(starX + 18f, starYPos - 18f, starX - 18f, starYPos + 18f, starPaint)
                }
            } else {
                // 아직 등장 전: 매우 투명한 별 자리만 표시
                starPaint.color = Color.parseColor("#22FFFFFF")
                starPaint.style = Paint.Style.STROKE
                starPaint.strokeWidth = 2f
                drawStar(canvas, centerX + 250f, startY + i * itemHeight - 15f, 15f, starPaint)
            }
        }
        paint.alpha = 255 // 알파 복구
        
        // 버튼 설정 (모든 브리핑이 끝난 후 표시)
        if (elapsedTime > 5 * briefingDelay) {
            val btnWidth = 260f
            val btnHeight = 110f
            val btnY = goalPopupRect.bottom - 160f
            
            // 다음 단계 버튼
            nextLevelRect.set(centerX + 30f, btnY, centerX + 30f + btnWidth, btnY + btnHeight)
            paint.color = colorGoalNextGreen
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(nextLevelRect, 20f, 20f, paint)
            
            paint.color = Color.BLACK
            paint.textSize = 38f
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(context.getString(R.string.next_level), nextLevelRect.centerX(), nextLevelRect.centerY() + 14f, paint)
            
            // 레벨 선택 버튼
            levelSelectRect.set(centerX - 30f - btnWidth, btnY, centerX - 30f, btnY + btnHeight)
            paint.color = colorGoalSelectPink
            canvas.drawRoundRect(levelSelectRect, 20f, 20f, paint)
            
            paint.color = Color.WHITE
            canvas.drawText(context.getString(R.string.level_select), levelSelectRect.centerX(), levelSelectRect.centerY() + 14f, paint)
        }
    }

    private fun drawFailPopup(canvas: Canvas) {
        if (!isFailPopupShowing) return
        
        val centerX = screenWidth / 2f
        val centerY = screenHeight / 2f
        val pWidth = 1000f
        val pHeight = 750f
        
        goalPopupRect.set(centerX - pWidth/2, centerY - pHeight/2, centerX + pWidth/2, centerY + pHeight/2)
        val elapsedTime = System.currentTimeMillis() - briefingStartTime
        
        // 배경
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(240, 20, 10, 10) // 약간 붉은 기운
        canvas.drawRoundRect(goalPopupRect, 40f, 40f, paint)
        
        // 네온 테두리 (빨간색)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 8f
        paint.color = Color.RED
        canvas.drawRoundRect(goalPopupRect, 40f, 40f, paint)
        
        // FAILED 텍스트
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 100f
        paint.color = if ((elapsedTime / 500) % 2 == 0L) Color.WHITE else Color.RED
        canvas.drawText(context.getString(R.string.failure), centerX, goalPopupRect.top + 120f, paint)
        
        // 실패 원인 브리핑
        val startY = goalPopupRect.top + 240f
        val itemHeight = 90f
        
        val failLabels = mutableListOf<String>()
        if (currentRunExploded) failLabels.add(context.getString(R.string.fail_drone_destroyed))
        if (isBonusStage && !bonusWin) failLabels.add(context.getString(R.string.fail_cpu_won))
        if (batteryLevel <= 0) failLabels.add(context.getString(R.string.fail_battery_depleted))
        
        for (i in failLabels.indices) {
            val alpha = (elapsedTime / 1000f).coerceIn(0f, 1f)
            paint.textSize = 50f
            paint.color = Color.WHITE
            paint.alpha = (alpha * 255).toInt()
            canvas.drawText(failLabels[i], centerX, startY + i * itemHeight, paint)
        }
        paint.alpha = 255
        
        // 버튼 설정 (애니메이션 후)
        if (elapsedTime > 1000) {
            val btnWidth = 260f
            val btnHeight = 110f
            val btnY = goalPopupRect.bottom - 160f
            
            // 재도전 버튼
            retryRect.set(centerX + 30f, btnY, centerX + 30f + btnWidth, btnY + btnHeight)
            paint.color = Color.parseColor("#FFC107") // Orange
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(retryRect, 20f, 20f, paint)
            
            paint.color = Color.BLACK
            paint.textSize = 38f
            canvas.drawText(context.getString(R.string.retry), retryRect.centerX(), retryRect.centerY() + 14f, paint)
            
            // 레벨 선택 버튼
            levelSelectRect.set(centerX - 30f - btnWidth, btnY, centerX - 30f, btnY + btnHeight)
            paint.color = colorGoalSelectPink
            canvas.drawRoundRect(levelSelectRect, 20f, 20f, paint)
            
            paint.color = Color.WHITE
            canvas.drawText(context.getString(R.string.level_select), levelSelectRect.centerX(), levelSelectRect.centerY() + 14f, paint)
        }
    }

    private fun drawStartCountdown(canvas: Canvas) {
        if (!isGameStarting) return
        
        val elapsed = System.currentTimeMillis() - gameStartTime
        val text = if (elapsed < 1500L) context.getString(R.string.ready) else context.getString(R.string.go)
        
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 150f
        paint.color = Color.WHITE
        
        // 외곽선 효과로 더 잘 보이게 함
        paint.strokeWidth = 4f
        paint.style = Paint.Style.STROKE
        paint.color = Color.CYAN
        canvas.drawText(text, screenWidth / 2f, screenHeight / 2f, paint)
        
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawText(text, screenWidth / 2f, screenHeight / 2f, paint)
    }

    private fun drawSettingsButton(canvas: Canvas) {
        val cx = settingsButtonRect.centerX()
        val cy = settingsButtonRect.centerY()
        val r = settingsButtonRect.width() / 2f
        
        // 톱니바퀴 아이콘 그리기 (단순화)
        canvas.drawCircle(cx, cy, r * 0.6f, gearPaint)
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45).toDouble())
            val x1 = (cx + Math.cos(angle) * r * 0.6f).toFloat()
            val y1 = (cy + Math.sin(angle) * r * 0.6f).toFloat()
            val x2 = (cx + Math.cos(angle) * r).toFloat()
            val y2 = (cy + Math.sin(angle) * r).toFloat()
            canvas.drawLine(x1, y1, x2, y2, gearPaint)
        }
    }
    
    private fun drawShieldStatus(canvas: Canvas) {
        if (isLevelSelectShowing || isGoalReached) return
        
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = 30f
        paint.style = Paint.Style.FILL
        
        // 드론 보호막 표시 (업그레이드 했을 때만 표시)
        if (droneShieldLevel > 0) {
            paint.color = Color.CYAN
            canvas.drawText(context.getString(R.string.drone_shield_status, currentDroneShields), 50f, 60f, paint)
        }
        
        // 택배 보호막 표시 (업그레이드 했을 때만 표시)
        if (packageShieldLevel > 0) {
            paint.color = Color.YELLOW
            canvas.drawText(context.getString(R.string.package_shield_status, currentPackageShields), 50f, 100f, paint)
        }
    }

    private fun drawShopButton(canvas: Canvas) {
        val cx = shopButtonRect.centerX()
        val cy = shopButtonRect.centerY()
        val r = shopButtonRect.width() / 2f
        
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#44FFEB3B") // 반투명 노란색 배경
        canvas.drawCircle(cx, cy, r, paint)
        
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = Color.YELLOW
        canvas.drawCircle(cx, cy, r, paint)
        
        // 장바구니/상점 아이콘 (간소화)
        paint.style = Paint.Style.FILL
        paint.textSize = 40f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("S", cx, cy + 15f, paint)
    }

    private fun drawBackground(canvas: Canvas) {
        if (currentLevel in 2..4) {
            // --- 레벨 2~4: 동영상 배경 대신 우주 느낌의 검은 배경 ---
            canvas.drawColor(Color.parseColor("#050505")) // 아주 어두운 검정
            
            val starOffsetX = -(cameraX * 0.1f) % screenWidth
            drawStarsLayer(canvas, starOffsetX)
            drawStarsLayer(canvas, starOffsetX + screenWidth)
            drawStarsLayer(canvas, starOffsetX - screenWidth)
            return
        }

        if (currentLevel < 2 || isBonusStage) {
            // --- 레벨 1 및 보너스 스테이지: 하이테크 격자무늬 배경 ---
            canvas.drawColor(Color.parseColor("#121212")) // 어두운 베이스
            
            // 격자 패턴 (그리드)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = Color.parseColor("#1AFFFFFF") // 아주 연한 흰색 격자
            
            val gridSize = 150f
            val gridOffsetX = -(cameraX * 0.8f) % gridSize
            
            // 가로선
            var gy = 0f
            while (gy < screenHeight) {
                canvas.drawLine(0f, gy, screenWidth.toFloat(), gy, paint)
                gy += gridSize
            }
            // 세로선
            var gx = gridOffsetX
            while (gx < screenWidth) {
                canvas.drawLine(gx, 0f, gx, screenHeight.toFloat(), paint)
                gx += gridSize
            }

            if (isBonusStage) {
                // 보너스 스테이지 전용 네온 데코레이션
                paint.color = Color.parseColor("#3300E5FF")
                paint.strokeWidth = 5f
                val neonLineY = screenHeight * 0.5f
                canvas.drawLine(0f, neonLineY - 60f, screenWidth.toFloat(), neonLineY - 60f, paint)
                canvas.drawLine(0f, neonLineY + 60f, screenWidth.toFloat(), neonLineY + 60f, paint)
            }
            return
        }
        
        if (currentLevel in 6..10 && !isBonusStage) {
            // --- 레벨 6~10: 밤바다 배경 (신비롭고 차분한 느낌) ---
            canvas.drawColor(Color.parseColor("#001524")) // 짙은 네이비/미드나잇 블루 베이스
            
            // 시간 기반 애니메이션 값 (파도 움직임용)
            val time = System.currentTimeMillis() / 1000.0
            val waveHeight = 15f // 파도 높이
            val waveFreq = 1.5 // 파도 속도
            val waveAnimY = (sin(time * waveFreq) * waveHeight).toFloat()
            
            // 레벨 9 전용 동적 수위 반영
            val baseWaterY = if (currentLevel == 9) {
                // [수정] 수위를 20% 더 높임 (0.65f -> 0.52f, amplitude 0.15f -> 0.18f)
                val bLevel = screenHeight * 0.52f
                val amp = screenHeight * 0.18f
                bLevel + (sin(time * 1.2) * amp).toFloat()
            } else {
                screenHeight * 0.7f
            }
            
            val waveSurfaceY = baseWaterY + waveAnimY
            
            // 1. 수평선 및 밤바다 물결 효과 (어두운 파란색)
            val waveOffsetX = -(cameraX * 0.2f + (time * 20.0).toFloat()) % screenWidth
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#112A46") // 짙은 물결 색상
            
            // 파도가 움직이는 느낌을 주기 위해 여러 층의 사각형 또는 Path를 사용
            for (i in -1..2) {
                val x = waveOffsetX + i * screenWidth
                canvas.drawRect(x, waveSurfaceY, x + screenWidth, screenHeight.toFloat(), paint)
            }
            
            // 2. 바다 위 달빛 반짝임 (은은한 화이트/블루) - 파도 높이에 맞춰 같이 움직임
            // [최적화] 모든 별이 아닌 일부(30%)만 반짝임 효과 적용 및 색상 파싱 최적화
            val glitterOffsetX = -(cameraX * 0.5f + (time * 40.0).toFloat()) % screenWidth
            paint.color = colorWaterGlitter
            for (i in backgroundStars.indices) {
                if (i % 3 != 0) continue // 3개 중 하나만 그림
                val star = backgroundStars[i]
                paint.alpha = (star.alpha * 0.4f).toInt()
                val gy = waveSurfaceY + (star.y % (screenHeight * 0.3f))
                canvas.drawCircle(star.x + glitterOffsetX, gy, star.size * 0.6f, paint)
            }
            paint.alpha = 255

            // 3. 밤하늘의 별 (바다 위 공간)
            val starOffsetX = -(cameraX * 0.1f) % screenWidth
            drawStarsLayer(canvas, starOffsetX)
            drawStarsLayer(canvas, starOffsetX + screenWidth)
            drawStarsLayer(canvas, starOffsetX - screenWidth)
        } else {
            // --- 레벨 2~5: 밤하늘 배경 ---
            val starOffsetX = -(cameraX * 0.1f) % screenWidth
            drawStarsLayer(canvas, starOffsetX)
            drawStarsLayer(canvas, starOffsetX + screenWidth)
            drawStarsLayer(canvas, starOffsetX - screenWidth)
        }
    }
    
    private fun drawStarsLayer(canvas: Canvas, offsetX: Float) {
        paint.style = Paint.Style.FILL
        for (star in backgroundStars) {
            paint.color = Color.WHITE
            paint.alpha = star.alpha
            canvas.drawCircle(star.x + offsetX, star.y, star.size, paint)
        }
        paint.alpha = 255
    }
    
    private fun drawCloudsLayer(canvas: Canvas, offsetX: Float) {
        for (cloud in backgroundClouds) {
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.alpha = cloud.alpha
            
            val cx = cloud.x + offsetX
            val cy = cloud.y
            val s = cloud.scale * 60f
            
            // 뭉게구름 표현 (원 3개를 겹쳐서 그림)
            canvas.drawCircle(cx, cy, s, paint)
            canvas.drawCircle(cx - s * 0.8f, cy + s * 0.2f, s * 0.7f, paint)
            canvas.drawCircle(cx + s * 0.8f, cy + s * 0.2f, s * 0.7f, paint)
        }
        paint.alpha = 255
    }

    private fun drawNeonRing(canvas: Canvas, cx: Float, cy: Float, radius: Float, theme: NeonTheme) {
        paint.style = Paint.Style.STROKE
        // 1. Glow
        paint.color = theme.glowColor
        paint.strokeWidth = 30f
        canvas.drawCircle(cx, cy, radius, paint)
        // 2. Mid
        paint.color = theme.midColor
        paint.strokeWidth = 12f
        canvas.drawCircle(cx, cy, radius, paint)
        // 3. Core
        paint.color = Color.WHITE
        paint.strokeWidth = 4f
        canvas.drawCircle(cx, cy, radius, paint)
    }

    private fun drawRollingRock(canvas: Canvas) {
        if (rollingRockState == MeteorState.WARNING) {
            if (rollingRockWarningCount % 2 == 0) {
                warningPaint.alpha = 120
                canvas.drawRect(0f, screenHeight * 0.2f, screenWidth.toFloat(), screenHeight * 0.8f, warningPaint)
                paint.style = Paint.Style.FILL; paint.color = Color.WHITE; paint.textSize = 60f; paint.textAlign = Paint.Align.CENTER
                val msg = if (!isPackageAttached) context.getString(R.string.rock_left_warn) else context.getString(R.string.rock_right_warn)
                canvas.drawText(msg, screenWidth / 2f, screenHeight / 2f, paint)
            }
        } else if (rollingRockState == MeteorState.ACTIVE) {
            canvas.save()
            canvas.translate(rollingRockX - cameraX, rollingRockY)
            canvas.rotate(rollingRockAngle)
            
            // 1. 그림자 레이어 (입체감용)
            paint.style = Paint.Style.FILL
            paint.color = Color.BLACK
            paint.alpha = 100
            canvas.drawPath(rollingRockPath, paint)
            
            // 2. 바위 본체 (입체감 강조를 위해 스케일을 살짝 줄여서 중첩)
            canvas.save()
            canvas.scale(0.95f, 0.95f)
            canvas.drawPath(rollingRockPath, rollingRockPaint)
            canvas.restore()
            
            // 3. 외곽선 및 디테일
            paint.color = Color.parseColor("#3E2723") // 어두운 갈색
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 10f
            canvas.drawPath(rollingRockPath, paint)
            
            // 4. 하이라이트 (빛을 받는 부분)
            paint.color = Color.parseColor("#8D6E63") // 밝은 갈색
            paint.strokeWidth = 4f
            canvas.drawPath(rollingRockPath, paint)

            canvas.restore()
        }
    }

    private fun drawLargeMeteor(canvas: Canvas) {
        if (largeMeteorState == MeteorState.WARNING) {
            // 결정된 영역(상단 또는 하단) 가로 경고 구역 표시
            if (largeMeteorWarningCount % 2 == 0) {
                warningPaint.alpha = 120
                val wy = if (largeMeteorIsTop) 0f else screenHeight * 0.5f
                canvas.drawRect(0f, wy, screenWidth.toFloat(), wy + screenHeight * 0.5f, warningPaint)
                
                // 경고 텍스트 표시
                paint.style = Paint.Style.FILL
                paint.color = Color.WHITE
                paint.textSize = 60f
                paint.textAlign = Paint.Align.CENTER
                val msg = if (largeMeteorIsTop) context.getString(R.string.meteor_top_warn) else context.getString(R.string.meteor_bottom_warn)
                canvas.drawText(msg, screenWidth / 2f, wy + screenHeight * 0.25f, paint)
            }
        } else if (largeMeteorState == MeteorState.ACTIVE) {
            // 유성운 (Trail) 효과 - 대형 운석 뒤에 여러 겹의 꼬리 그리기
            paint.style = Paint.Style.FILL
            val trailCount = 6
            for (i in 1..trailCount) {
                val offX = largeMeteorVX * i * 2.5f
                paint.color = Color.parseColor("#E53935")
                paint.alpha = 150 - (i * 20)
                canvas.save()
                canvas.translate(largeMeteorX - cameraX - offX, largeMeteorY)
                val scale = 1f - (i * 0.12f)
                canvas.scale(scale, scale)
                canvas.drawPath(largeMeteorPath, paint)
                canvas.restore()
            }

            // 대형 운석 그리기
            canvas.save()
            canvas.translate(largeMeteorX - cameraX, largeMeteorY)
            
            // 본체
            canvas.drawPath(largeMeteorPath, largeMeteorPaint)
            
            // 디테일 (어두운 부분)
            paint.color = Color.parseColor("#B71C1C")
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 10f
            canvas.drawPath(largeMeteorPath, paint)
            
            // 발광 효과
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#44FF0000")
            canvas.drawCircle(0f, 0f, screenHeight / 5f, paint)
            
            canvas.restore()
        }
    }

    private fun showLevel12Guide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(60, 60, 60, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#E61A1A1A"))
                    setStroke(5, Color.RED)
                    cornerRadius = 40f
                }
            }

            val title = TextView(context).apply {
                text = context.getString(R.string.tut_level12_title)
                setTextColor(Color.RED)
                textSize = 28f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            
            val desc = TextView(context).apply {
                text = context.getString(R.string.tut_level12_msg)
                setTextColor(Color.WHITE)
                textSize = 18f
                setLineSpacing(0f, 1.2f)
                gravity = Gravity.CENTER
                setPadding(0, 30, 0, 40)
            }

            val btn = Button(context).apply {
                text = context.getString(R.string.tut_level12_btn)
                setTextColor(Color.BLACK)
                setBackgroundColor(Color.RED)
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }

            layout.addView(title)
            layout.addView(desc)
            layout.addView(btn)
            dialog.setContentView(layout)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showLevel13Guide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(60, 60, 60, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#E61A1A1A"))
                    setStroke(5, Color.parseColor("#FFC107")) // Yellow
                    cornerRadius = 40f
                }
            }

            val title = TextView(context).apply {
                text = context.getString(R.string.tut_level13_title)
                setTextColor(Color.parseColor("#FFC107"))
                textSize = 28f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            
            val desc = TextView(context).apply {
                text = context.getString(R.string.tut_level13_msg)
                setTextColor(Color.WHITE)
                textSize = 18f
                setLineSpacing(0f, 1.2f)
                gravity = Gravity.CENTER
                setPadding(0, 30, 0, 40)
            }

            val btn = Button(context).apply {
                text = context.getString(R.string.tut_level13_btn)
                setTextColor(Color.BLACK)
                setBackgroundColor(Color.parseColor("#FFC107"))
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }

            layout.addView(title)
            layout.addView(desc)
            layout.addView(btn)
            dialog.setContentView(layout)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            dialog.setCancelable(false)
            dialog.show()
        }
    }
    private fun showLevel14Guide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(60, 60, 60, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#E61A1A1A"))
                    setStroke(5, Color.parseColor("#795548")) // Brown
                    cornerRadius = 40f
                }
            }

            val title = TextView(context).apply {
                text = context.getString(R.string.tut_level14_title)
                setTextColor(Color.parseColor("#A1887F"))
                textSize = 28f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            
            val desc = TextView(context).apply {
                text = context.getString(R.string.tut_level14_msg)
                setTextColor(Color.WHITE)
                textSize = 18f
                setLineSpacing(0f, 1.2f)
                gravity = Gravity.CENTER
                setPadding(0, 30, 0, 40)
            }

            val btn = Button(context).apply {
                text = context.getString(R.string.tut_level14_btn)
                setTextColor(Color.BLACK)
                setBackgroundColor(Color.parseColor("#A1887F"))
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }

            layout.addView(title)
            layout.addView(desc)
            layout.addView(btn)
            dialog.setContentView(layout)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showLevel8Guide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(60, 60, 60, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#E61A1A1A"))
                    setStroke(5, Color.parseColor("#00E5FF"))
                    cornerRadius = 40f
                }
            }

            val title = TextView(context).apply {
                text = context.getString(R.string.tut_level8_title)
                setTextColor(Color.parseColor("#00E5FF"))
                textSize = 28f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            
            val desc = TextView(context).apply {
                text = context.getString(R.string.tut_level8_msg)
                setTextColor(Color.WHITE)
                textSize = 18f
                setLineSpacing(0f, 1.2f)
                gravity = Gravity.CENTER
                setPadding(0, 30, 0, 40)
            }

            val btn = Button(context).apply {
                text = context.getString(R.string.tut_level8_btn)
                setTextColor(Color.BLACK)
                setBackgroundColor(Color.parseColor("#00E5FF"))
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }

            layout.addView(title)
            layout.addView(desc)
            layout.addView(btn)
            dialog.setContentView(layout)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showLevel9Guide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(60, 60, 60, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#E61A1A1A"))
                    setStroke(5, Color.parseColor("#F50057"))
                    cornerRadius = 40f
                }
            }

            val title = TextView(context).apply {
                text = context.getString(R.string.tut_level9_title)
                setTextColor(Color.parseColor("#F50057"))
                textSize = 28f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            
            val desc = TextView(context).apply {
                text = context.getString(R.string.tut_level9_msg)
                setTextColor(Color.WHITE)
                textSize = 18f
                setLineSpacing(0f, 1.2f)
                gravity = Gravity.CENTER
                setPadding(0, 30, 0, 40)
            }

            val btn = Button(context).apply {
                text = context.getString(R.string.tut_level9_btn)
                setTextColor(Color.BLACK)
                setBackgroundColor(Color.parseColor("#F50057"))
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }

            layout.addView(title)
            layout.addView(desc)
            layout.addView(btn)
            dialog.setContentView(layout)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showWelcomeGuide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

            val mainLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(80, 60, 80, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#EE1A1A1A"))
                    setStroke(5, Color.CYAN)
                    cornerRadius = 40f
                }
            }

            val titleText = TextView(context).apply { 
                text = context.getString(R.string.tut_welcome_title)
                setTextColor(Color.CYAN)
                textSize = 30f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 30)
            }
            mainLayout.addView(titleText)

            val msgText = TextView(context).apply { 
                text = context.getString(R.string.tut_welcome_msg)
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 50)
            }
            mainLayout.addView(msgText)

            val startButton = Button(context).apply {
                text = context.getString(R.string.start_game)
                setTextColor(Color.BLACK)
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.CYAN)
                    cornerRadius = 20f
                }
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }
            mainLayout.addView(startButton)

            dialog.setContentView(mainLayout)
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showDiveGuide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

            val mainLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(80, 60, 80, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#EE001524")) // 밤바다 느낌의 어두운 남색
                    setStroke(5, Color.parseColor("#00B0FF")) // 시안색 테두리
                    cornerRadius = 40f
                }
            }

            val titleText = TextView(context).apply { 
                text = context.getString(R.string.tut_dive_title)
                setTextColor(Color.parseColor("#00B0FF"))
                textSize = 30f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 30)
            }
            mainLayout.addView(titleText)

            val msgText = TextView(context).apply { 
                text = context.getString(R.string.tut_dive)
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 50)
            }
            mainLayout.addView(msgText)

            val startButton = Button(context).apply {
                text = context.getString(R.string.start_game)
                setTextColor(Color.BLACK)
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#00B0FF"))
                    cornerRadius = 20f
                }
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }
            mainLayout.addView(startButton)

            dialog.setContentView(mainLayout)
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showRaceGuide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

            val mainLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(80, 60, 80, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#EE1A1A1A"))
                    setStroke(5, Color.CYAN)
                    cornerRadius = 40f
                }
            }

            val titleText = TextView(context).apply { 
                text = context.getString(R.string.tut_race_title)
                setTextColor(Color.CYAN)
                textSize = 30f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 30)
            }
            mainLayout.addView(titleText)

            val msgText = TextView(context).apply { 
                text = "${context.getString(R.string.tut_explain_race)}\n\n${context.getString(R.string.tut_race_boost)}"
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 50)
            }
            mainLayout.addView(msgText)

            val startButton = Button(context).apply {
                text = context.getString(R.string.start_game)
                setTextColor(Color.BLACK)
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.CYAN)
                    cornerRadius = 20f
                }
                setOnClickListener { 
                    dialog.dismiss()
                    // 팝업 닫힐 때 카운트다운 리셋하여 사용자가 준비할 시간을 줌
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }
            mainLayout.addView(startButton)

            dialog.setContentView(mainLayout)
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showPillarGuide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

            val mainLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(80, 60, 80, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#EE1A1A1A"))
                    setStroke(5, Color.parseColor("#76FF03")) // Green
                    cornerRadius = 40f
                }
            }

            val titleText = TextView(context).apply { 
                text = context.getString(R.string.tut_pillar_title)
                setTextColor(Color.parseColor("#76FF03"))
                textSize = 30f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 30)
            }
            mainLayout.addView(titleText)

            val msgText = TextView(context).apply { 
                text = context.getString(R.string.tut_pillar)
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 50)
            }
            mainLayout.addView(msgText)

            val startButton = Button(context).apply {
                text = context.getString(R.string.start_game)
                setTextColor(Color.BLACK)
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#76FF03"))
                    cornerRadius = 20f
                }
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }
            mainLayout.addView(startButton)

            dialog.setContentView(mainLayout)
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showFlipGuide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

            val mainLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(80, 60, 80, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#EE1A1A1A"))
                    setStroke(5, Color.parseColor("#00E5FF")) // Cyan border
                    cornerRadius = 40f
                }
            }

            val titleText = TextView(context).apply { 
                text = context.getString(R.string.tut_flip_title)
                setTextColor(Color.parseColor("#00E5FF"))
                textSize = 30f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 30)
            }
            mainLayout.addView(titleText)

            val msgText = TextView(context).apply { 
                text = context.getString(R.string.tut_flip_desc)
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 50)
            }
            mainLayout.addView(msgText)

            val startButton = Button(context).apply {
                text = context.getString(R.string.start_game)
                setTextColor(Color.BLACK)
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#00E5FF"))
                    cornerRadius = 20f
                }
                setOnClickListener { 
                    dialog.dismiss()
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }
            mainLayout.addView(startButton)

            dialog.setContentView(mainLayout)
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun showMeteorGuide() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

            val mainLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(80, 60, 80, 60)
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#EE1A1A1A"))
                    setStroke(5, Color.YELLOW)
                    cornerRadius = 40f
                }
            }

            val titleText = TextView(context).apply { 
                text = context.getString(R.string.tut_meteor_title)
                setTextColor(Color.YELLOW)
                textSize = 30f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 30)
            }
            mainLayout.addView(titleText)

            val msgText = TextView(context).apply { 
                text = context.getString(R.string.tut_meteor)
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 50)
            }
            mainLayout.addView(msgText)

            val startButton = Button(context).apply {
                text = context.getString(R.string.start_game)
                setTextColor(Color.BLACK)
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.YELLOW)
                    cornerRadius = 20f
                }
                setOnClickListener { 
                    dialog.dismiss()
                    // 팝업 닫힐 때 카운트다운 리셋
                    gameStartTime = System.currentTimeMillis()
                    isGameStarting = true
                }
            }
            mainLayout.addView(startButton)

            dialog.setContentView(mainLayout)
            dialog.setCancelable(false)
            dialog.show()
        }
    }

    private fun openShopDialog() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

            val mainLayout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(60, 40, 60, 40)
                gravity = Gravity.CENTER
                val bg = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#EE1A1A1A"))
                    setStroke(5, Color.WHITE)
                    cornerRadius = 40f
                }
                background = bg
            }

            val totalStars = getTotalStarsEarned()
            val availableStars = totalStars - totalSpentStars

            val titleText = TextView(context).apply { 
                text = context.getString(R.string.shop)
                setTextColor(Color.WHITE)
                textSize = 35f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 10)
            }
            mainLayout.addView(titleText)

            val starsText = TextView(context).apply { 
                text = context.getString(R.string.stars_available, availableStars)
                setTextColor(Color.YELLOW)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 50)
            }
            mainLayout.addView(starsText)

            val menuLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            fun createNeonButton(label: String, color: Int, onClick: () -> Unit): View {
                val container = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(30, 40, 30, 40)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(15, 0, 15, 0)
                    }
                    val bg = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.parseColor("#33000000"))
                        setStroke(4, color)
                        cornerRadius = 25f
                    }
                    background = bg
                    setOnClickListener { onClick() }
                }
                
                val txt = TextView(context).apply {
                    text = label
                    setTextColor(color)
                    textSize = 16f
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.2f)
                }
                container.addView(txt)
                
                val costTxt = TextView(context).apply {
                    text = context.getString(R.string.cost_stars)
                    setTextColor(Color.parseColor("#AAFFFFFF"))
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(0, 20, 0, 0)
                }
                container.addView(costTxt)
                
                return container
            }

            // 1. 드론 보호막 (시안)
            menuLayout.addView(createNeonButton(context.getString(R.string.upgrade_drone_shield, droneShieldLevel), Color.CYAN) {
                if (availableStars >= 5) {
                    droneShieldLevel++
                    totalSpentStars += 5
                    saveUpgrades()
                    dialog.dismiss()
                    openShopDialog()
                }
            })

            // 2. 배터리 업그레이드 (핑크)
            menuLayout.addView(createNeonButton(context.getString(R.string.upgrade_battery, batteryUpgradeLevel), colorGoalSelectPink) {
                if (availableStars >= 5) {
                    batteryUpgradeLevel++
                    totalSpentStars += 5
                    saveUpgrades()
                    dialog.dismiss()
                    openShopDialog()
                }
            })

            // 3. 택배 보호막 (옐로우)
            menuLayout.addView(createNeonButton(context.getString(R.string.upgrade_package_shield, packageShieldLevel), Color.YELLOW) {
                if (availableStars >= 5) {
                    packageShieldLevel++
                    totalSpentStars += 5
                    saveUpgrades()
                    dialog.dismiss()
                    openShopDialog()
                }
            })

            mainLayout.addView(menuLayout)

            val closeButton = Button(context).apply {
                text = context.getString(R.string.exit_shop)
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.TRANSPARENT)
                textSize = 18f
                setPadding(0, 40, 0, 0)
                setOnClickListener { dialog.dismiss() }
            }
            mainLayout.addView(closeButton)

            dialog.setContentView(mainLayout)
            dialog.show()
            
            // 다이얼로그 크기 조절 (가로로 길게)
            dialog.window?.setLayout((screenWidth * 0.85f).toInt(), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun openSettingsDialog() {
        (context as? MainActivity)?.runOnUiThread {
            val dialog = Dialog(context)
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(50, 50, 50, 50)
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#EE1A1A1A"))
            }

            // 자이로 설정
            val gyroLayout = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val gyroText = TextView(context).apply { text = context.getString(R.string.gyro_on_off); setTextColor(Color.WHITE); textSize = 20f }
            val gyroSwitch = Switch(context).apply { isChecked = isGyroEnabled; setOnCheckedChangeListener { _, isChecked -> isGyroEnabled = isChecked } }
            gyroLayout.addView(gyroText)
            gyroLayout.addView(gyroSwitch)
            layout.addView(gyroLayout)

            // 자이로 보정 버튼
            val calibButton = Button(context).apply {
                text = context.getString(R.string.calibrate)
                setOnClickListener {
                    gyroBaseX = gyroX
                    gyroBaseY = gyroY
                }
            }
            layout.addView(calibButton)

            // 현재 자이로 값 표시 (보정 확인용)
            val gyroValueText = TextView(context).apply { 
                setTextColor(Color.YELLOW)
                textSize = 14f
                setPadding(0, 20, 0, 20)
            }
            layout.addView(gyroValueText)
            
            // 실시간 업데이트를 위한 스레드 (다이얼로그 내에서만)
            val updateThread = object : Runnable {
                override fun run() {
                    if (dialog.isShowing) {
                        gyroValueText.text = "Tilt X: ${String.format(java.util.Locale.US, "%.2f", gyroX - gyroBaseX)}, Y: ${String.format(java.util.Locale.US, "%.2f", gyroY - gyroBaseY)}"
                        gyroValueText.postDelayed(this, 100)
                    }
                }
            }
            gyroValueText.post(updateThread)

            // 조이스틱 위치 변경 버튼
            val posButton = Button(context).apply {
                text = context.getString(R.string.joystick_pos)
                setOnClickListener {
                    // 좌우 반전
                    val leftX = leftJoystick?.centerX ?: 0f
                    val rightX = rightJoystick?.centerX ?: 0f
                    leftJoystick?.centerX = rightX
                    leftJoystick?.stickX = rightX
                    rightJoystick?.centerX = leftX
                    rightJoystick?.stickX = leftX
                }
            }
            layout.addView(posButton)

            // 메인 메뉴 버튼
            val menuButton = Button(context).apply {
                text = context.getString(R.string.main_menu)
                setOnClickListener {
                    dialog.dismiss()
                    showLevelSelection()
                }
            }
            layout.addView(menuButton)

            // 종료 버튼
            val exitButton = Button(context).apply {
                text = context.getString(R.string.exit_game)
                setOnClickListener {
                    (context as? MainActivity)?.finish()
                }
            }
            layout.addView(exitButton)

            dialog.setContentView(layout)
            dialog.show()
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            // 가로 모드이므로 X, Y 축을 적절히 매핑 (기기마다 다를 수 있으나 보통 X:세로, Y:가로 느낌)
            // 가로 모드(Landscape)에서는 Y가 상하, X가 좌우 느낌이 됨
            gyroX = event.values[1] // Horizontal tilt
            gyroY = event.values[0] // Vertical tilt
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

    override fun performClick(): Boolean { super.performClick(); return true }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, h1: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) { 
        stop()
        stopAudio()
        sensorManager?.unregisterListener(this)
    }

    private fun startAudio() {
        if (isAudioRunning) return
        isAudioRunning = true
        val sampleRate = 44100
        val bufferSize = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build())
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack?.play()

        audioThread = Thread {
            val samples = ShortArray(bufferSize)
            var angle = 0.0
            var chargeAngle = 0.0
            val random = java.util.Random()
            while (isAudioRunning) {
                for (i in samples.indices) {
                    // 드론 엔진 느낌을 위해 단순 사인파가 아닌 합성파 사용
                    val freq = currentFrequency.toDouble()
                    val s1 = sin(angle)
                    val s2 = 0.5 * sin(angle * 2.1) // 불협화 배음
                    val noise = (random.nextFloat() * 2 - 1) * 0.1 // 엔진 노이즈
                    
                    var finalSample = (s1 + s2 + noise) * 32767.0 * currentVolume / 1.6
                    
                    // 충전 중일 때 고주파 험(Hum)음 추가
                    if (isCharging) {
                        val chargeFreq = 800.0 // 고주파음
                        finalSample += sin(chargeAngle) * 32767.0 * 0.15 // 15% 볼륨으로 추가
                        
                        chargeAngle += 2.0 * Math.PI * chargeFreq / sampleRate
                        if (chargeAngle > 2.0 * Math.PI) chargeAngle -= 2.0 * Math.PI
                    }
                    
                    samples[i] = finalSample.toInt().toShort()
                    
                    angle += 2.0 * Math.PI * freq / sampleRate
                    if (angle > 2.0 * Math.PI) angle -= 2.0 * Math.PI
                }
                audioTrack?.write(samples, 0, samples.size)
            }
        }
        audioThread?.start()
    }

    private fun stopAudio() {
        isAudioRunning = false
        audioThread?.join()
        audioTrack?.stop()
        audioTrack?.release()
        audioTrack = null
    }
}