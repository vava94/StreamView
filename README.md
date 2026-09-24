# StreamView Module (`streamview`)

A `TextureView`-based video surface for Android with aspect-ratio handling, rotation, and rounded corners. It is the rendering target for the `rtsp` module (or any `MediaCodec`-based pipeline).

- **Package:** `com.catanddev.streamview`
- **Minimum SDK:** 28 (Android 9)
- **Dependencies:** androidx.appcompat, androidx.core-ktx, material

---

## 1. What it does

`StreamView` wraps a `TextureView` and provides:

- **Automatic aspect-ratio measurement** for incoming video frames.
- **Two scale modes:** `CENTER_INSIDE` (letterbox) and `CENTER_CROP` (fill and crop).
- **Rotation support** — width/height are swapped automatically for 90° and 270° rotations.
- **Rounded corners** via a `corner_radius` XML attribute or the `cornerRadius` property.
- **A stable `Surface`** handed to the decoder, with a readiness callback.
- **A sensible default** (16:9 fullscreen) until the real stream resolution arrives.

`StreamView` **owns its `Surface`**: it creates it from the `SurfaceTexture` and releases it when the texture is destroyed. Downstream decoders (e.g. `RtspController.destroy()`) must **not** release it.

---

## 2. Usage

### 2.1 Layout

```xml
<com.catanddev.streamview.StreamView
    android:id="@+id/streamView"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    app:corner_radius="16dp" />
```

`corner_radius` is defined in the module's `attrs.xml`, so `app:` resolves automatically when you depend on the module.

### 2.2 Programmatic creation

```kotlin
val streamView = StreamView(context)                    // default
val streamView = StreamView(context, attrs)             // from XML attrs
val streamView = StreamView(context, attrs, defStyleAttr)
```

### 2.3 Feeding sizes from the decoder

Call these whenever the real video geometry is known (SPS parse or decoder `INFO_OUTPUT_FORMAT_CHANGED`):

```kotlin
streamView.setVideoSize(width, height)
streamView.setVideoRotation(rotation)   // 0, 90, 180, 270
```

Both trigger `requestLayout()`. Values are ignored unless they are valid (`width > 0 && height > 0`; rotation multiple of 90 within `0..270`).

---

## 3. Public API

### Constructors

`StreamView(context)`, `StreamView(context, attrs)`, `StreamView(context, attrs, defStyleAttr)`.

### Properties and methods

| Member | Description |
|---|---|
| `enum ScaleType { CENTER_INSIDE, CENTER_CROP }` | Letterbox vs. fill-and-crop (default `CENTER_INSIDE`). |
| `var cornerRadius: Float` | Corner rounding radius; re-applies the outline automatically. 0 disables clipping. |
| `fun setVideoSize(width: Int, height: Int)` | Set the known video resolution; re-measures. |
| `fun setVideoRotation(rotation: Int)` | Set rotation `0/90/180/270`; swaps effective width/height for 90°/270°. |
| `fun adjustMaxVideoSize()` | Fallback guess: fill the screen at 16:9 until the real size arrives. Called automatically on init. |
| `fun getSurface(): Surface?` | Valid `Surface` for the decoder, or `null` if the texture is not ready yet. |
| `fun isSurfaceReady(): Boolean` | Whether the `Surface` exists and is valid. |
| `fun setSurfaceReadyCallback(cb: SurfaceReadyCallback?)` | Fires once (`onSurfaceReady()`) when the `SurfaceTexture` becomes available. |
| `val currentWidth: Int` / `val currentHeight: Int` | Measured size — useful for `RtspController.updateViewSize()`. |

### Measurement model

`onMeasure` computes the displayed size from the current video size + rotation, the parent `MeasureSpec`, and the `ScaleType`:

- `EXACTLY` → use the parent size.
- `AT_MOST` → shrink to fit (`CENTER_INSIDE`) or expand-and-crop (`CENTER_CROP`).
- Unspecified → natural video size (rotated).

Before any size is known (`mHasVideoSize == false`), the view falls back to `super.onMeasure` and uses the initial 16:9 guess from `adjustMaxVideoSize()`.

---

## 4. Integration with the `rtsp` module

```kotlin
val controller = RtspController(
    context,
    RtspController.OPERATION_MODE.RTSP,
    streamView.getSurface()!!,           // wait for isSurfaceReady() first
    streamView.width,
    streamView.height,
    null
)

// Keep the view in sync with the real stream geometry.
controller.onVideoSizeChanged = { width, height, rotation ->
    runOnUiThread {
        if (controller.isActive) {
            streamView.setVideoSize(width, height)
            streamView.setVideoRotation(rotation)
        }
    }
}

controller.initRTSP(url.toUri(), login, password)
controller.start(true, false, false)
```

**Lifecycle notes:**

- Restart on `onResume()` only if the user was watching and `streamView.isSurfaceReady()` is `true`:

```kotlin
if (::controller.isInitialized && mIsPlaying && streamView.isSurfaceReady()) {
    controller.start(true, false, false)
}
```

- On size changes of the view itself, call `controller.updateViewSize(streamView.width, streamView.height)`.
- The `Surface` you pass to `RtspController` is borrowed; `StreamView` releases it when its texture is destroyed and recreates it when the texture returns.

---

## 5. Compatibility

- `minSdk = 28` (Android 9).
- Uses only APIs available on API 28: `TextureView`, `Outline`/`ViewOutlineProvider`, `SurfaceTexture`.
- `<suppress>` `ViewConstructor` is applied because the class sets up its own `SurfaceTextureListener`.

---

## 6. Debugging

- Module-level `DEBUG` flag is off by default. Set it to `true` temporarily to log `initView()` and lifecycle events.
- If video does not appear, the most common cause is calling `getSurface()` before the texture is ready — subscribe via `setSurfaceReadyCallback`, or check `isSurfaceReady()`.
- If the picture is stretched, verify that `setVideoSize`/`setVideoRotation` are actually being called (they are the only inputs to `onMeasure`).