package cc.novelia.app.reader

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VariableFontWeightRangeTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun readsFirstCollectionFaceAndIgnoresOtherAxesAndTruncatedTables() {
        val file = temporary.newFile()
        val data = ByteBuffer.allocate(100).apply {
            putInt(0x74746366).putInt(0x10000).putInt(1).putInt(16) // TTC header
            putInt(0x10000).putShort(1).put(ByteArray(6)) // first face
            putInt(0x66766172).putInt(0).putInt(44).putInt(56) // fvar directory entry
            putInt(0x10000).putShort(16).putShort(2).putShort(2).putShort(20).putInt(0)
            putInt(0x77647468).put(ByteArray(16)) // wdth
            putInt(0x77676874).putInt(300 shl 16).putInt(350 shl 16).putInt(600 shl 16).putInt(0)
        }
        file.writeBytes(data.array())
        assertEquals(300f..600f, fontWeightRange(file))
        file.writeBytes(data.array().copyOf(99))
        assertNull(fontWeightRange(file))
        data.putInt(36, -1) // offset interpreted as an unsigned 32-bit value
        file.writeBytes(data.array())
        assertNull(fontWeightRange(file))
    }
}
