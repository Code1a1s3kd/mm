package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class GreetingScreenshotTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun greeting_screenshot() {
    composeTestRule.setContent { 
      MyApplicationTheme { 
        GlassPlayerCard(
          videoId = "jfKfPfyJRdk",
          isPlaying = false,
          currentTime = 45.0,
          duration = 180.0,
          trackTitle = "ألحان هادئة للاسترخاء والتركيز",
          trackAuthor = "ريمكس لوفاي",
          volume = 80f,
          isMuted = false,
          isLooping = false,
          onPlayPauseToggle = { },
          onSeek = { },
          onSkipNext = { },
          onSkipPrevious = { },
          onMuteToggle = { },
          onLoopToggle = { },
          onVolumeChange = { }
        )
      } 
    }

    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/greeting.png")
  }
}
