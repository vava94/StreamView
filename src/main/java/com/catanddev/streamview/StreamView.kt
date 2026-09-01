package com.catanddev.streamview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import kotlin.math.min
import androidx.core.content.withStyledAttributes


/**
 * Пользовательский View для отображения потокового видео с поддержкой масштабирования,
 * поворота и скругления углов.
 * 
 * Основные функции:
 * - Автоматическое масштабирование видео (CENTER_INSIDE / CENTER_CROP)
 * - Настройка скругления углов через XML-атрибуты
 * - Поддержка поворота видео
 * - Привязка к SurfaceTexture для отображения видео
 */

@SuppressLint("ViewConstructor")
class StreamView : TextureView {

    private companion object {
        val TAG = StreamView::class.java.simpleName
        val DEBUG = false
    }

    /**
     * Интерфейс для уведомления о готовности Surface.
     */
    interface SurfaceReadyCallback {
        /**
         * Вызывается, когда Surface готов к использованию.
         */
        fun onSurfaceReady()
    }


    // region Свойства

    /** Основная поверхность для отображения видео. Доступна только для чтения. */
    private var mSurface: Surface? = null


    /** Текущие размеры SurfaceTexture. */
    private var mSurfaceWidth = 0
    private var mSurfaceHeight = 0

    /** Исходные размеры видео. */
    private var mVideoWidth = 0
    private var mVideoHeight = 0

    /** Угол поворота видео (0, 90, 180, 270 градусов). */
    private var mVideoRotation = 0

    /** Флаг, указывающий, что размеры видео известны. */
    private var mHasVideoSize = false

    /** Handler для операций в UI-потоке. */
    private val uiHandler = Handler(Looper.getMainLooper())



    // endregion

    // region Конструкторы

    /**
     * Конструктор для программного создания view.
     *
     * @param context Контекст приложения
     */
    constructor(context: Context) : this(context, null)

    /**
     * Конструктор для создания view из XML-макета.
     *
     * @param context Контекст приложения
     * @param attrs Атрибуты стиля из XML
     */
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)

    /**
     * Конструктор с атрибутами стиля.
     *
     * @param context Контекст приложения
     * @param attrs Атрибуты стиля из XML
     * @param defStyleAttr Ссылка на атрибут стиля
     */
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr) {
        initView(context, attrs, defStyleAttr)
    }

    // endregion

    // region Инициализация

    /**
     * Инициализация компонентов view при создании.
     * Настраивает SurfaceTextureListener и обрабатывает XML-атрибуты.
     */
    init {
        surfaceTextureListener = SurfaceTextureListenerImpl(this)
    }

    /**
     * Инициализация основных параметров view.
     *
     * @param context Контекст приложения
     * @param attrs Атрибуты стиля из XML
     * @param defStyleAttr Ссылка на атрибут стиля
     */
    private fun initView(context: Context, attrs: AttributeSet?, defStyleAttr: Int) {
        if (DEBUG) Log.i(TAG, "initView()")
        // MediaCodecHelper.initialize(context, /*glRenderer*/ "")
        getCornerRadius(attrs)
        applyCornerRadius()
        adjustMaxVideoSize()
    }

    // endregion

    // region Типы масштабирования

    /**
     * Тип масштабирования для отображения видео.
     *
     * @property CENTER_INSIDE Вписывает видео полностью, сохраняя пропорции.
     * @property CENTER_CROP Заполняет всю доступную область, обрезая лишнее.
     */
    enum class ScaleType {
        CENTER_INSIDE,  // вписываем полностью, сохраняя пропорции
        CENTER_CROP     // заполняем всю область, обрезая лишнее
    }

    // endregion

    // region Свойства с геттерами/сеттерами

    /** Текущий тип масштабирования. По умолчанию - CENTER_INSIDE. */
    private var scaleType = ScaleType.CENTER_INSIDE

    /**
     * Радиус скругления углов view.
     * Изменение значения автоматически применяет новый радиус.
     */
    var cornerRadius = 0f
        set(value) {
            if (field != value) {
                field = value
                applyCornerRadius()
            }
        }

    // endregion

    // region Callback для уведомления о готовности Surface


    /**
     * Регистрирует callback для уведомления о готовности Surface.
     *
     * @param callback Callback, который будет вызван при готовности Surface
     */
    fun setSurfaceReadyCallback(callback: SurfaceReadyCallback?) {
        this.surfaceReadyCallback = callback
    }

    /**
     * Приватная переменная для хранения callback.
     */
    private var surfaceReadyCallback: SurfaceReadyCallback? = null

    // endregion

    // region Методы настройки видео

    /**
     * Устанавливает размер видео от декодера.
     * Вызывается при получении SPS из потока.
     */
    fun setVideoSize(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            mVideoWidth = width
            mVideoHeight = height
            mHasVideoSize = true
            requestLayout()
        }
    }

    /**
     * Устанавливает поворот видео.
     * @param rotation угол поворота в градусах (0, 90, 180, 270)
     */
    fun setVideoRotation(rotation: Int) {
        if (rotation in 0..270 && rotation % 90 == 0) {
            mVideoRotation = rotation
            requestLayout()
        }
    }

    /**
     * Возвращает текущую ширину view для использования в RtspController
     */
    val currentWidth: Int
        get() = measuredWidth

    /**
     * Возвращает текущую высоту view для использования в RtspController
     */
    val currentHeight: Int
        get() = measuredHeight

    /**
     * Устанавливает максимальный размер видео на основе размера экрана.
     * По умолчанию устанавливает соотношение сторон 16:9 (0.5625).
     */
    fun adjustMaxVideoSize() {
        val displayMetrics = context.resources.displayMetrics
        val screenWidth = displayMetrics.widthPixels
        val screenHeight = displayMetrics.heightPixels

        val (maxVideoWidth, maxVideoHeight) = if (screenWidth > screenHeight) {
            screenWidth to (screenWidth * 0.5625).toInt()
        } else {
            screenHeight to (screenHeight * 0.5625).toInt()
        }

        mVideoWidth = maxVideoWidth
        mVideoHeight = maxVideoHeight
        mHasVideoSize = true
        requestLayout()
    }

    // endregion

    // region Измерение view

    /**
     * Метод вызывается при измерении view.
     * Рассчитывает размеры с учетом типа масштабирования и поворота видео.
     *
     * @param widthMeasureSpec Спецификация ширины от родителя
     * @param heightMeasureSpec Спецификация высоты от родителя
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Если размеры видео неизвестны, используем стандартное измерение
        if (!mHasVideoSize || mVideoWidth <= 0 || mVideoHeight <= 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }

        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)

        // Реальные размеры видео с учетом поворота
        val (effW, effH) = if (mVideoRotation % 180 == 0) {
            mVideoWidth.toFloat() to mVideoHeight.toFloat()
        } else {
            mVideoHeight.toFloat() to mVideoWidth.toFloat()
        }

        // Желаемые размеры с учетом режима измерения
        val desiredWidth = when (widthMode) {
            MeasureSpec.EXACTLY -> widthSize.toFloat() // Фиксированный размер от родителя
            MeasureSpec.AT_MOST -> min(widthSize.toFloat(), effW) // Ограничение сверху
            else -> effW // Используем размер видео
        }
        val desiredHeight = when (heightMode) {
            MeasureSpec.EXACTLY -> heightSize.toFloat()
            MeasureSpec.AT_MOST -> min(heightSize.toFloat(), effH)
            else -> effH
        }

        // Коэффициенты масштабирования
        val scaleX = desiredWidth / effW
        val scaleY = desiredHeight / effH

        // Выбор коэффициента масштабирования
        val scale = when (scaleType) {
            ScaleType.CENTER_INSIDE -> min(scaleX, scaleY) // Вписываем полностью
            ScaleType.CENTER_CROP -> maxOf(scaleX, scaleY) // Заполняем, обрезаем лишнее
        }

        val finalWidth = (effW * scale).toInt()
        val finalHeight = (effH * scale).toInt()

        setMeasuredDimension(
            resolveSize(finalWidth, widthMeasureSpec),
            resolveSize(finalHeight, heightMeasureSpec)
        )
    }

    // endregion

    // region Работа со скруглением углов

    /**
     * Получает радиус скругления из атрибутов XML.
     *
     * @param attrs Атрибуты стиля из XML
     */
    private fun getCornerRadius(attrs: AttributeSet?) {
        context?.let { ctx ->
            ctx.withStyledAttributes(attrs, R.styleable.StreamView) {
                cornerRadius = getDimension(R.styleable.StreamView_corner_radius, 0f)
            }
        }
    }

    /**
     * Применяет скругление углов к view.
     * Создает outline с закругленными углами и включает clip, если радиус > 0.
     */
    private fun applyCornerRadius() {
        if (cornerRadius > 0f) {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
                }
            }
            clipToOutline = true
        } else {
            clipToOutline = false
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
    }

    /**
     * Проверяет, готов ли Surface для работы.
     *
     * @return true, если Surface создан и готов к использованию
     */
    fun isSurfaceReady(): Boolean {
        return mSurface != null && mSurface!!.isValid
    }



    /**
     * Получает Surface для отображения видео.
     *
     * @return Surface или null, если не готов
     */
    fun getSurface(): Surface? {
        return if (isSurfaceReady()) mSurface else null
    }
    // endregion

    // region Внутренние классы

    /**
     * Реализация SurfaceTextureListener для обработки событий поверхности.
     * Отслеживает создание, изменение размера и разрушение SurfaceTexture.
     */
    private class SurfaceTextureListenerImpl(val streamView: StreamView) : SurfaceTextureListener {

        private var mSurfaceWidth = 0
        private var mSurfaceHeight = 0

        override fun onSurfaceTextureAvailable(
            surfaceTexture: SurfaceTexture,
            width: Int,
            height: Int
        ) {
            streamView.mSurface = Surface(surfaceTexture)
            mSurfaceWidth = width
            mSurfaceHeight = height

            // Вызываем callback о готовности Surface
            streamView.surfaceReadyCallback?.onSurfaceReady()
        }

        override fun onSurfaceTextureDestroyed(p0: SurfaceTexture): Boolean {
            streamView.mSurface?.release()
            streamView.mSurface = null
            return true
        }

        override fun onSurfaceTextureSizeChanged(
            p0: SurfaceTexture,
            width: Int,
            height: Int
        ) {
            mSurfaceWidth = width
            mSurfaceHeight = height
        }

        override fun onSurfaceTextureUpdated(p0: SurfaceTexture) {
            //TODO("Not yet implemented")
        }
    }

    // endregion
}
