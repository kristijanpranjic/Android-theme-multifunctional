package com.example.mazdamfd.launcher

/** What the upper (square) LCD shows; the LCD button on the radio steps through them. */
enum class LcdMode { EQUALIZER, WAVE, YAKUZA, SMILEY, JDM }

/**
 * Pictures for the upper LCD, on its [EQ_BANDS] x [EQ_ROWS] grid of squares (40 x 10).
 * Each returns which squares are lit for animation frame [t] (one frame = [LCD_FRAME_MS] ms).
 */
object LcdArt {
    const val W = EQ_BANDS
    const val H = EQ_ROWS

    private fun grid(rows: List<String>) = rows.map { r -> BooleanArray(r.length) { r[it] == '#' } }

    // ヤクザ, hand-drawn for 10 squares of height
    private val YA = listOf(
        ".........", "...#.....", "...#.....", "#########", "...#...#.", "...#..#..", "...#.....", "....#....", "....#....", "....#....")
    private val KU = listOf(
        ".........", "...#.....", "..######.", ".#.....#.", "#......#.", "......#..", ".....#...", "....#....", "..##.....", "##.......")
    private val ZA = listOf(
        "........#.#", "..#...#..#.", "..#...#....", "##########.", "..#...#....", "..#...#....", "..#...#....", "......#....", ".....#.....", "..###......")
    private val yakuza: List<BooleanArray> = join(listOf(YA, KU, ZA), gap = 2)

    private fun join(parts: List<List<String>>, gap: Int): List<BooleanArray> {
        val rows = (0 until H).map { y -> parts.joinToString(".".repeat(gap)) { it[y] } }
        return grid(rows)
    }

    /** "JDM AS F*CK" in the radio's 5 x 7 dot font, rows 1..7 of the 10. */
    private val jdm: List<BooleanArray> = run {
        val text = "JDM AS F*CK"
        val rows = Array(H) { StringBuilder() }
        for (ch in text) {
            val g = GLYPHS[ch]
            for (y in 0 until H) {
                val gy = y - 2
                rows[y].append(if (g != null && gy in 0..6) g[gy].replace('1', '#').replace('0', '.') else ".....").append('.')
            }
        }
        grid(rows.map { it.toString() })
    }

    /** Scrolls [pic] across the grid; [rightward] = enters on the left and moves right. */
    private fun scroll(pic: List<BooleanArray>, t: Int, rightward: Boolean): Array<BooleanArray> {
        val pw = pic[0].size; val span = pw + W
        val step = t % span
        val x0 = if (rightward) step - pw else W - step
        return Array(H) { y -> BooleanArray(W) { x -> (x - x0).let { it in 0 until pw && pic[y][it] } } }
    }

    // smiley with both arms raised; the arms go up and down together
    private val FACE = listOf(
        "...####...", ".##....##.", ".#.#..#.#.", "#..#..#..#", "#........#",
        "#.#....#.#", "#..####..#", ".#......#.", ".##....##.", "...####...")
    private fun smiley(t: Int): Array<BooleanArray> {
        val g = Array(H) { BooleanArray(W) }
        val fx = 15
        FACE.forEachIndexed { y, r -> r.forEachIndexed { x, c -> if (c == '#') g[y][fx + x] = true } }
        val up = (t / 4) % 2 == 0                     // about 0.5 s per position
        // left arm from the face side (col 14, row 6) out and up to a hand; mirrored on the right
        val arm = if (up) listOf(13 to 5, 12 to 4, 11 to 3, 10 to 2, 9 to 1, 8 to 0, 9 to 0, 8 to 1)
                  else listOf(13 to 6, 12 to 5, 11 to 4, 10 to 4, 9 to 3, 8 to 2, 9 to 2, 8 to 3)
        for ((x, y) in arm) { g[y][x] = true; g[y][fx + 9 + (fx - x)] = true }
        return g
    }

    fun frame(mode: LcdMode, t: Int): Array<BooleanArray>? = when (mode) {
        LcdMode.YAKUZA -> scroll(yakuza, t, rightward = true)
        LcdMode.JDM -> scroll(jdm, t, rightward = false)
        LcdMode.SMILEY -> smiley(t)
        else -> null                                  // equalizer / wave are drawn from the music
    }
}

const val LCD_FRAME_MS = 120L
