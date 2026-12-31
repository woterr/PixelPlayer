package com.theveloper.pixelplay.presentation.components.jam

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class QrMatrixTest {
    @Test
    fun `a code holds one cell for each block, not one for each pixel`() {
        val code = QrMatrix.encode("https://music.youtube.com/watch?v=eVli-tstM5E")!!
        assertThat(code.size).isLessThan(80)
    }
}
