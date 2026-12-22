package com.shilapi.xcertplay

import android.view.Surface
import android.view.TextureView
import com.shilapi.xcertplay.media.AndroidMediaSink
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import android.os.Looper
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class SvmRecoveryTest {
    private fun set(host: CarPlayHostActivity, name: String, value: Any) {
        host.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(host, value)
    }
    private fun recover(host: CarPlayHostActivity) {
        host.javaClass.getDeclaredMethod("recoverSvmVideo", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(host, 0, 0)
    }
    @Test fun survivingTextureRebindsAndRequestsPictureWithoutSurfaceCallback() {
        val host = Robolectric.buildActivity(CarPlayHostActivity::class.java).get()
        val output = mock(AndroidMediaSink::class.java)
        val surface = mock(Surface::class.java)
        `when`(surface.isValid).thenReturn(true)
        set(host, "sink", output)
        set(host, "hostAppearanceResumed", true)
        set(host, "videoView", object : TextureView(host) { override fun isAttachedToWindow() = true })
        @Suppress("UNCHECKED_CAST")
        val owner = host.javaClass.getDeclaredField("videoSurfaceOwner").apply { isAccessible = true }.get(host) as CarPlayVideoSurfaceOwner<Surface>
        owner.replace(surface, false)
        recover(host)
        recover(host) // resume + stopped duplicates are coalesced
        verify(output, times(1)).setSurface(110, surface)
        verify(output, times(1)).refreshPicture(110)
    }
    @Test fun invalidSurfaceIsRetriedAndStopsAfterSuccess() {
        val host = Robolectric.buildActivity(CarPlayHostActivity::class.java).get()
        val output = mock(AndroidMediaSink::class.java)
        val surface = mock(Surface::class.java)
        `when`(surface.isValid).thenReturn(false)
        set(host, "sink", output)
        set(host, "hostAppearanceResumed", true)
        set(host, "videoView", object : TextureView(host) { override fun isAttachedToWindow() = true })
        @Suppress("UNCHECKED_CAST")
        val owner = host.javaClass.getDeclaredField("videoSurfaceOwner").apply { isAccessible = true }.get(host) as CarPlayVideoSurfaceOwner<Surface>
        owner.replace(surface, false)
        recover(host)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        verifyNoInteractions(output)
        `when`(surface.isValid).thenReturn(true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        verify(output).setSurface(110, surface)
        verify(output).refreshPicture(110)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        verifyNoMoreInteractions(output)
    }
    @Test fun invalidSurfaceHasFiniteRetriesAndNewCameraCycleCancelsOldWork() {
        val host = Robolectric.buildActivity(CarPlayHostActivity::class.java).get()
        val output = mock(AndroidMediaSink::class.java)
        val surface = mock(Surface::class.java)
        `when`(surface.isValid).thenReturn(false)
        set(host, "sink", output)
        set(host, "hostAppearanceResumed", true)
        set(host, "videoView", object : TextureView(host) { override fun isAttachedToWindow() = true })
        @Suppress("UNCHECKED_CAST")
        val owner = host.javaClass.getDeclaredField("videoSurfaceOwner").apply { isAccessible = true }.get(host) as CarPlayVideoSurfaceOwner<Surface>
        owner.replace(surface, false)
        recover(host)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        `when`(surface.isValid).thenReturn(true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        verifyNoInteractions(output) // Exhaustion must not leave a polling loop behind.
        `when`(surface.isValid).thenReturn(false)
        recover(host)
        set(host, "svmRecoveryGeneration", 1)
        `when`(surface.isValid).thenReturn(true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        verifyNoInteractions(output)
    }

}
