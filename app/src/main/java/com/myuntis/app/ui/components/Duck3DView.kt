package com.myuntis.app.ui.components

import android.opengl.Matrix
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.Utils
import com.myuntis.app.data.repository.DuckModelSource
import com.myuntis.app.data.repository.DuckModelStorage
import com.myuntis.app.domain.model.DuckAnimation
import com.myuntis.app.domain.model.DuckAppearanceState
import com.myuntis.app.domain.model.DuckFace
import com.myuntis.app.domain.model.DuckNodes
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

private object FilamentNativeInit {
    private val initialized = AtomicBoolean(false)

    fun ensureInitialized() {
        if (initialized.compareAndSet(false, true)) {
            Utils.init()
        }
    }
}

@Composable
fun Duck3DViewport(
    modelStorage: DuckModelStorage,
    modelSource: DuckModelSource,
    appearance: DuckAppearanceState,
    oneShotAnimation: DuckAnimation?,
    oneShotNonce: Int,
    onOneShotFinished: () -> Unit,
    onTapDuck: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var glbBuffer by remember(modelSource) { mutableStateOf<ByteBuffer?>(null) }
    var loadError by remember(modelSource) { mutableStateOf(false) }

    LaunchedEffect(modelSource) {
        loadError = false
        glbBuffer = if (modelSource == DuckModelSource.NONE) {
            null
        } else {
            runCatching { modelStorage.readModelBytes() }.getOrNull()
        }
    }

    if (modelSource == DuckModelSource.NONE || loadError) {
        PlushDuckIllustrationFallback(
            appearance = appearance,
            onClick = onTapDuck,
            modifier = modifier
        )
        return
    }

    val buffer = glbBuffer
    if (buffer == null) {
        Box(modifier = modifier)
        return
    }

    var yawDegrees by remember { mutableFloatStateOf(-14f) }
    val currentAppearance by rememberUpdatedState(appearance)
    val currentOneShot by rememberUpdatedState(oneShotAnimation)
    val currentOnFinished by rememberUpdatedState(onOneShotFinished)

    val rendererHolder = remember(context, modelSource) {
        runCatching {
            DuckFilamentController(
                context = context,
                glbBuffer = buffer,
                onOneShotFinished = { currentOnFinished() }
            )
        }.onFailure {
            loadError = true
        }.getOrNull()
    }

    if (rendererHolder == null) {
        PlushDuckIllustrationFallback(
            appearance = appearance,
            onClick = onTapDuck,
            modifier = modifier
        )
        return
    }

    LaunchedEffect(rendererHolder, appearance.visibleNodes) {
        rendererHolder.applyVisibleNodes(appearance.visibleNodes)
    }

    LaunchedEffect(rendererHolder, appearance.ambientAnimation, oneShotAnimation, oneShotNonce) {
        val anim = currentOneShot ?: currentAppearance.ambientAnimation
        rendererHolder.playAnimation(anim, isOneShot = currentOneShot != null)
    }

    LaunchedEffect(rendererHolder, yawDegrees) {
        rendererHolder.setYawDegrees(yawDegrees)
    }

    DisposableEffect(rendererHolder) {
        rendererHolder.start()
        onDispose {
            rendererHolder.destroy()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false
                    rendererHolder.attachTextureView(this)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Tight hitbox centered on the duck body/head so empty space around it stays click-through
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 3.dp)
                .size(width = 56.dp, height = 66.dp)
                .clip(RoundedCornerShape(28.dp))
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        yawDegrees = (yawDegrees + dragAmount * 0.65f) % 360f
                    }
                }
                .clickable(onClick = onTapDuck)
                .semantics { contentDescription = "Plüsch-Ente" }
                .testTag("duck_3d_viewport")
        )
    }
}

/**
 * Un-circled, transparent-background Canvas plush duck shown only when no valid .glb
 * file is available yet. Adapts face & accessories to [appearance].
 */
@Composable
private fun PlushDuckIllustrationFallback(
    appearance: DuckAppearanceState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "duck_bob")
    val bobOffset by infiniteTransition.animateFloat(
        initialValue = -2f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "duck_bob_y"
    )

    val nodes = appearance.visibleNodes
    val duckYellow = Color(0xFFFFD54F)
    val duckShade = Color(0xFFF6B926)
    val beakOrange = Color(0xFFFF8F2B)
    val eyeColor = Color(0xFF231F20)

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val bobPx = bobOffset * (h / 108f)

            translate(top = bobPx) {
                // Soft contact shadow directly under feet (no enclosing circle)
                drawOval(
                    color = Color.Black.copy(alpha = 0.14f),
                    topLeft = Offset(w * 0.25f, h * 0.88f),
                    size = Size(w * 0.50f, h * 0.08f)
                )

                // Feet
                drawOval(
                    color = beakOrange,
                    topLeft = Offset(w * 0.30f, h * 0.82f),
                    size = Size(w * 0.17f, h * 0.09f)
                )
                drawOval(
                    color = beakOrange,
                    topLeft = Offset(w * 0.53f, h * 0.82f),
                    size = Size(w * 0.17f, h * 0.09f)
                )

                // Body
                val bodyColor = when {
                    "Outfit_Raincoat" in nodes -> Color(0xFF2D9CDB)
                    "Outfit_Sweater" in nodes -> Color(0xFFE05A47)
                    "Outfit_Hoodie" in nodes -> Color(0xFF5C6BC0)
                    "Outfit_Pajama" in nodes -> Color(0xFF8E9AAF)
                    "Outfit_Tshirt" in nodes -> Color(0xFF26A69A)
                    else -> duckYellow
                }
                drawOval(
                    color = bodyColor,
                    topLeft = Offset(w * 0.21f, h * 0.46f),
                    size = Size(w * 0.58f, h * 0.41f)
                )

                // Belly highlight
                if (bodyColor == duckYellow) {
                    drawOval(
                        color = Color(0xFFFFE57F),
                        topLeft = Offset(w * 0.31f, h * 0.54f),
                        size = Size(w * 0.38f, h * 0.27f)
                    )
                }

                // Wings
                drawOval(
                    color = if (bodyColor == duckYellow) duckShade else bodyColor.copy(alpha = 0.85f),
                    topLeft = Offset(w * 0.14f, h * 0.53f),
                    size = Size(w * 0.16f, h * 0.25f)
                )
                drawOval(
                    color = if (bodyColor == duckYellow) duckShade else bodyColor.copy(alpha = 0.85f),
                    topLeft = Offset(w * 0.70f, h * 0.53f),
                    size = Size(w * 0.16f, h * 0.25f)
                )

                // Scarf
                if ("Outfit_Scarf" in nodes) {
                    drawRoundRect(
                        color = Color(0xFFD32F2F),
                        topLeft = Offset(w * 0.29f, h * 0.47f),
                        size = Size(w * 0.42f, h * 0.09f),
                        cornerRadius = CornerRadius(12f, 12f)
                    )
                    drawRoundRect(
                        color = Color(0xFFB71C1C),
                        topLeft = Offset(w * 0.55f, h * 0.51f),
                        size = Size(w * 0.11f, h * 0.18f),
                        cornerRadius = CornerRadius(8f, 8f)
                    )
                }

                // Head
                drawCircle(
                    color = duckYellow,
                    radius = w * 0.24f,
                    center = Offset(w * 0.50f, h * 0.33f)
                )

                // Tuft when no head covering
                if (DuckNodes.TUFT in nodes) {
                    val tuftPath = Path().apply {
                        moveTo(w * 0.48f, h * 0.11f)
                        quadraticTo(w * 0.44f, h * 0.02f, w * 0.52f, h * 0.05f)
                        quadraticTo(w * 0.57f, h * 0.01f, w * 0.55f, h * 0.11f)
                        close()
                    }
                    drawPath(tuftPath, color = duckShade)
                }

                // Headgear accessories
                when {
                    "Acc_Beanie" in nodes -> {
                        drawArc(
                            color = Color(0xFFC62828),
                            startAngle = 180f,
                            sweepAngle = 180f,
                            useCenter = true,
                            topLeft = Offset(w * 0.27f, h * 0.07f),
                            size = Size(w * 0.46f, h * 0.26f)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = w * 0.055f,
                            center = Offset(w * 0.50f, h * 0.06f)
                        )
                    }
                    "Outfit_RaincoatHood" in nodes -> {
                        drawArc(
                            color = Color(0xFF2D9CDB),
                            startAngle = 175f,
                            sweepAngle = 190f,
                            useCenter = false,
                            topLeft = Offset(w * 0.23f, h * 0.08f),
                            size = Size(w * 0.54f, h * 0.40f),
                            style = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
                        )
                    }
                    "Acc_PartyHat" in nodes -> {
                        val hat = Path().apply {
                            moveTo(w * 0.50f, h * 0.01f)
                            lineTo(w * 0.37f, h * 0.17f)
                            lineTo(w * 0.63f, h * 0.17f)
                            close()
                        }
                        drawPath(hat, color = Color(0xFFAB47BC))
                    }
                }

                // Cheeks
                drawCircle(
                    color = Color(0xFFFF8A80).copy(alpha = 0.45f),
                    radius = w * 0.05f,
                    center = Offset(w * 0.34f, h * 0.38f)
                )
                drawCircle(
                    color = Color(0xFFFF8A80).copy(alpha = 0.45f),
                    radius = w * 0.05f,
                    center = Offset(w * 0.66f, h * 0.38f)
                )

                // Eyes based on face state
                if ("Acc_Sunglasses" in nodes) {
                    drawRoundRect(
                        color = Color(0xFF1F242D),
                        topLeft = Offset(w * 0.33f, h * 0.27f),
                        size = Size(w * 0.15f, h * 0.09f),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawRoundRect(
                        color = Color(0xFF1F242D),
                        topLeft = Offset(w * 0.52f, h * 0.27f),
                        size = Size(w * 0.15f, h * 0.09f),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawLine(
                        color = Color(0xFF1F242D),
                        start = Offset(w * 0.47f, h * 0.30f),
                        end = Offset(w * 0.53f, h * 0.30f),
                        strokeWidth = 3f
                    )
                } else {
                    when (appearance.face) {
                        DuckFace.SLEEPY -> {
                            drawLine(
                                color = eyeColor,
                                start = Offset(w * 0.36f, h * 0.31f),
                                end = Offset(w * 0.44f, h * 0.31f),
                                strokeWidth = 3.5f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = eyeColor,
                                start = Offset(w * 0.56f, h * 0.31f),
                                end = Offset(w * 0.64f, h * 0.31f),
                                strokeWidth = 3.5f,
                                cap = StrokeCap.Round
                            )
                        }
                        DuckFace.SAD -> {
                            drawCircle(eyeColor, radius = w * 0.036f, center = Offset(w * 0.40f, h * 0.32f))
                            drawCircle(eyeColor, radius = w * 0.036f, center = Offset(w * 0.60f, h * 0.32f))
                            drawLine(
                                color = eyeColor,
                                start = Offset(w * 0.35f, h * 0.27f),
                                end = Offset(w * 0.43f, h * 0.25f),
                                strokeWidth = 3f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = eyeColor,
                                start = Offset(w * 0.65f, h * 0.27f),
                                end = Offset(w * 0.57f, h * 0.25f),
                                strokeWidth = 3f,
                                cap = StrokeCap.Round
                            )
                        }
                        else -> {
                            drawCircle(eyeColor, radius = w * 0.040f, center = Offset(w * 0.40f, h * 0.30f))
                            drawCircle(eyeColor, radius = w * 0.040f, center = Offset(w * 0.60f, h * 0.30f))
                            drawCircle(Color.White, radius = w * 0.014f, center = Offset(w * 0.39f, h * 0.29f))
                            drawCircle(Color.White, radius = w * 0.014f, center = Offset(w * 0.59f, h * 0.29f))
                        }
                    }

                    if ("Acc_Glasses" in nodes) {
                        drawCircle(
                            color = Color(0xFF37474F),
                            radius = w * 0.072f,
                            center = Offset(w * 0.40f, h * 0.305f),
                            style = Stroke(width = 3f)
                        )
                        drawCircle(
                            color = Color(0xFF37474F),
                            radius = w * 0.072f,
                            center = Offset(w * 0.60f, h * 0.305f),
                            style = Stroke(width = 3f)
                        )
                    }
                }

                // Beak
                drawOval(
                    color = beakOrange,
                    topLeft = Offset(w * 0.41f, h * 0.36f),
                    size = Size(w * 0.18f, h * 0.095f)
                )

                // Book in wing when learning / exam
                if ("Acc_Book" in nodes) {
                    drawRoundRect(
                        color = Color(0xFF3949AB),
                        topLeft = Offset(w * 0.64f, h * 0.58f),
                        size = Size(w * 0.22f, h * 0.17f),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(w * 0.67f, h * 0.60f),
                        size = Size(w * 0.16f, h * 0.04f),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 3.dp)
                .size(width = 56.dp, height = 66.dp)
                .clip(RoundedCornerShape(28.dp))
                .clickable(onClick = onClick)
                .semantics { contentDescription = "Plüsch-Ente" }
                .testTag("duck_placeholder_badge")
        )
    }
}

private class DuckFilamentController(
    private val context: android.content.Context,
    glbBuffer: ByteBuffer,
    private val onOneShotFinished: () -> Unit
) {
    private val choreographer = Choreographer.getInstance()
    private val displayHelper = DisplayHelper(context)
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
        isOpaque = false
    }

    private val engine: Engine
    private val renderer: Renderer
    private val scene: Scene
    private val view: View
    private val cameraEntity: Int
    private val camera: Camera
    private val sunLightEntity: Int
    private val fillLightEntity: Int
    private val indirectLight: IndirectLight
    private val materialProvider: UbershaderProvider
    private val assetLoader: AssetLoader
    private val resourceLoader: ResourceLoader
    private var asset: FilamentAsset? = null
    private var swapChain: SwapChain? = null

    private val animationIndexByName = LinkedHashMap<String, Int>()
    private var currentAnimation: DuckAnimation = DuckAnimation.IDLE
    private var currentAnimIsOneShot: Boolean = false
    private var animationStartNanos: Long = 0L
    private var oneShotNotified: Boolean = false

    private var baseTransform = FloatArray(16)
    private val rootMatrix = FloatArray(16)
    private val rotMatrix = FloatArray(16)
    private var yawDegrees: Float = -14f

    private var started = false
    private var destroyed = false

    private var attachedTextureView: TextureView? = null
    private var displayAttached = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (destroyed || !started) return
            choreographer.postFrameCallback(this)
            renderFrame(frameTimeNanos)
        }
    }

    init {
        FilamentNativeInit.ensureInitialized()

        engine = Engine.create()
        renderer = engine.createRenderer()
        renderer.clearOptions = renderer.clearOptions.apply {
            clear = true
            clearColor = floatArrayOf(0f, 0f, 0f, 0f)
        }

        scene = engine.createScene()
        view = engine.createView().apply {
            this.scene = this@DuckFilamentController.scene
            blendMode = View.BlendMode.TRANSLUCENT
            isPostProcessingEnabled = false
        }

        cameraEntity = EntityManager.get().create()
        camera = engine.createCamera(cameraEntity)
        view.camera = camera

        indirectLight = IndirectLight.Builder()
            .irradiance(1, floatArrayOf(0.92f, 0.90f, 0.86f))
            .intensity(28_000f)
            .build(engine)
        scene.indirectLight = indirectLight

        sunLightEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1.0f, 0.98f, 0.94f)
            .intensity(95_000f)
            .direction(-0.32f, -0.78f, -0.54f)
            .castShadows(false)
            .build(engine, sunLightEntity)
        scene.addEntity(sunLightEntity)

        fillLightEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.88f, 0.94f, 1.0f)
            .intensity(42_000f)
            .direction(0.55f, -0.25f, -0.75f)
            .castShadows(false)
            .build(engine, fillLightEntity)
        scene.addEntity(fillLightEntity)

        materialProvider = UbershaderProvider(engine)
        assetLoader = AssetLoader(engine, materialProvider, EntityManager.get())
        resourceLoader = ResourceLoader(engine, true)

        val loaded = assetLoader.createAsset(glbBuffer)
            ?: throw IllegalStateException("glTF asset could not be parsed")
        resourceLoader.loadResources(loaded)
        loaded.releaseSourceData()
        scene.addEntities(loaded.entities)
        asset = loaded

        // Fit model closely into viewport so hitbox matches the duck silhouette
        val bbox = loaded.boundingBox
        val half = bbox.halfExtent
        val maxExtent = max(half[0], max(half[1], half[2])).coerceAtLeast(0.1f)
        val scale = 0.80f / maxExtent
        val cx = bbox.center[0]
        val minY = bbox.center[1] - half[1]
        val cz = bbox.center[2]
        Matrix.setIdentityM(baseTransform, 0)
        Matrix.scaleM(baseTransform, 0, scale, scale, scale)
        Matrix.translateM(baseTransform, 0, -cx, -minY, -cz)
        updateRootTransform()

        // Frame slightly above + to the right for adorable 3/4 view centered in viewport
        camera.lookAt(
            0.22, 0.72, 2.22,
            0.0, 0.66, 0.0,
            0.0, 1.0, 0.0
        )

        val animator = loaded.instance.animator
        for (i in 0 until animator.animationCount) {
            val name = animator.getAnimationName(i)
            if (name.isNotBlank()) {
                animationIndexByName[name.lowercase()] = i
            }
        }

        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface, uiHelper.swapChainFlags)
                if (!displayAttached) {
                    val display = attachedTextureView?.display
                    if (display != null) {
                        displayHelper.attach(renderer, display)
                        displayAttached = true
                    }
                }
            }

            override fun onDetachedFromSurface() {
                if (displayAttached) {
                    displayHelper.detach()
                    displayAttached = false
                }
                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                }
                swapChain = null
            }

            override fun onResized(width: Int, height: Int) {
                view.viewport = com.google.android.filament.Viewport(0, 0, width, height)
                val aspect = width.toDouble() / height.coerceAtLeast(1).toDouble()
                camera.setProjection(34.0, aspect, 0.1, 20.0, Camera.Fov.VERTICAL)
            }
        }
    }

    fun attachTextureView(textureView: TextureView) {
        attachedTextureView = textureView
        uiHelper.attachTo(textureView)
    }

    fun start() {
        if (destroyed || started) return
        started = true
        animationStartNanos = System.nanoTime()
        choreographer.postFrameCallback(frameCallback)
    }

    fun playAnimation(animation: DuckAnimation, isOneShot: Boolean) {
        currentAnimation = animation
        currentAnimIsOneShot = isOneShot
        animationStartNanos = System.nanoTime()
        oneShotNotified = false
    }

    fun setYawDegrees(degrees: Float) {
        yawDegrees = degrees
        updateRootTransform()
    }

    fun applyVisibleNodes(visibleNodes: Set<String>) {
        val currentAsset = asset ?: return
        for (nodeName in DuckNodes.ALL_WARDROBE_NODES) {
            val show = nodeName in visibleNodes
            val entities = currentAsset.getEntitiesByName(nodeName)
            for (entity in entities) {
                setSubtreeVisibility(currentAsset, entity, show)
            }
        }
    }

    private fun setSubtreeVisibility(currentAsset: FilamentAsset, entity: Int, visible: Boolean) {
        val rm = engine.renderableManager
        if (rm.hasComponent(entity)) {
            val inst = rm.getInstance(entity)
            rm.setLayerMask(inst, 0xff, if (visible) 0xff else 0x00)
        }
        val tm = engine.transformManager
        if (tm.hasComponent(entity)) {
            val tInst = tm.getInstance(entity)
            val count = tm.getChildCount(tInst)
            if (count > 0) {
                val children = IntArray(count)
                tm.getChildren(tInst, children)
                for (child in children) {
                    val childName = currentAsset.getName(child)
                    val isNamedWardrobeNode = childName != null && (
                        childName.startsWith("Duck_") ||
                            childName.startsWith("Face_") ||
                            childName.startsWith("Outfit_") ||
                            childName.startsWith("Acc_")
                        )
                    if (!isNamedWardrobeNode) {
                        setSubtreeVisibility(currentAsset, child, visible)
                    }
                }
            }
        }
    }

    private fun updateRootTransform() {
        val currentAsset = asset ?: return
        val tm = engine.transformManager
        if (!tm.hasComponent(currentAsset.root)) return
        Matrix.setRotateM(rotMatrix, 0, yawDegrees, 0f, 1f, 0f)
        Matrix.multiplyMM(rootMatrix, 0, rotMatrix, 0, baseTransform, 0)
        tm.setTransform(tm.getInstance(currentAsset.root), rootMatrix)
    }

    private fun renderFrame(frameTimeNanos: Long) {
        if (!uiHelper.isReadyToRender) return
        val sc = swapChain ?: return
        val currentAsset = asset

        if (currentAsset != null) {
            val animator = currentAsset.instance.animator
            val clipIdx = animationIndexByName[currentAnimation.clipName.lowercase()]
                ?: animationIndexByName["idle"]
            if (clipIdx != null && animator.animationCount > clipIdx) {
                val duration = animator.getAnimationDuration(clipIdx).coerceAtLeast(0.1f)
                val elapsedSec = ((frameTimeNanos - animationStartNanos) / 1_000_000_000f).coerceAtLeast(0f)
                if (currentAnimIsOneShot && elapsedSec >= duration) {
                    animator.applyAnimation(clipIdx, duration)
                    animator.updateBoneMatrices()
                    if (!oneShotNotified) {
                        oneShotNotified = true
                        onOneShotFinished()
                    }
                } else {
                    val time = if (currentAnimIsOneShot) elapsedSec else (elapsedSec % duration)
                    animator.applyAnimation(clipIdx, time)
                    animator.updateBoneMatrices()
                }
            }
        }

        if (renderer.beginFrame(sc, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        started = false
        choreographer.removeFrameCallback(frameCallback)
        if (displayAttached) {
            displayHelper.detach()
            displayAttached = false
        }
        attachedTextureView = null
        uiHelper.detach()
        swapChain?.let { engine.destroySwapChain(it) }
        swapChain = null
        asset?.let {
            scene.removeEntities(it.entities)
            assetLoader.destroyAsset(it)
        }
        asset = null
        resourceLoader.destroy()
        assetLoader.destroy()
        materialProvider.destroyMaterials()
        materialProvider.destroy()
        scene.removeEntity(sunLightEntity)
        scene.removeEntity(fillLightEntity)
        engine.destroyEntity(sunLightEntity)
        engine.destroyEntity(fillLightEntity)
        engine.destroyIndirectLight(indirectLight)
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        EntityManager.get().destroy(sunLightEntity)
        EntityManager.get().destroy(fillLightEntity)
        engine.destroy()
    }
}
