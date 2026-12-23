package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.deleteIfExists
import com.fileapex.io.path
import com.fileapex.io.writeBytes
import com.fileapex.util.Base64Std
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A one second, 6.5 KB H.264 clip made with avconvert. */
private const val CLIP_BASE64 =
        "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" +
        "/+jOPORgn/2wy96/o+SY9fuqnwfT761X+iLiNwehkNOz3PjXJnG+nbDK6SY/RN+obbPRr7dAP9dXPoTl9XpbKckTKxRpp7WigiXX" +
        "uV8p6VHenUES1Xr2TX86X6PzINLs19m0n1DZaW3+nYR0CXe/eXoPrtdn0ov2H+lXT0ZZH1ohDML7/Ven+IMVP/XVxJ/pvzlOov2/" +
        "lTYr9MEm99ewQp/1cGBR6r+/tv/LEJ79+232D7SfChGen/t/VlsckK03/KH9+dj3fXX/onSpuwQnv5aZXBhfv12/qPPJ8AAAAPwh" +
        "6igJ/fx4t/f7m2YlHm/MkKXJOdaf+SnGOI8d+RpGzXPft/Lf/LVdTkTr7B6uHDGvr+3yyvQXNR3KlKdL6PmlfCIlJSXDTR9/zo/z" +
        "pfMQ7ep239P6TfPc/2vTf6ExV0q+dZeAj35/ev9J9XYRv9+yvoj30ki85Ui/T5SgiXYT9Q2u6/R9DxJ2Yu/sOb7ig0vQe2HFsH6n" +
        "7Cp/IdVpWt2ynfdH+zzsEl++0zlMrXnOXpY5MUAZ0VOzm6/SeghODU2QTGs/p8SurJvTED1vp95WtLb3ik/cmJS7pD30Pvf2hRu7" +
        "vfeqYJC3+22mCHv6kqYKC993ddlSLduum+AAAAEmIessCf5xK7Xa+m1VDJkvVL//ztdBfo3TzUtauEyFl69/WShC5IIz2bO51l/0" +
        "XuohUC+jJ+WmvkJYP9LvnIvt6D1BE9K59HcLnS/Z/ne40H/02PpsU+v/QhdPgVQQ03U7SD8hrwmJDK0dOHhEwYDoedKtq5zlBffe" +
        "/2z/p8MN0mXevT/Z0JGqqjxKju5Shol8qvAxoybyDByFRF9e+l3UEafeL6brsp0/0/6K/zqAvXs0ftBlWuL/b8Nlo9enpE3ZAxZ+" +
        "z4unxjumRMNq/LalS/rdcLygndr392U67p/zVgoQn9J/pxadHJf+evp+v0JBDX95TLflRHf1BJf5dy3+mIe72vZZqP/xQKaH79Ne" +
        "uxIbJ3Pe/p20eu/+/ncWn++jv9LV9J/4AAAA5SHsMAn4JmcXM+n10q6kJ2W50qC/+i1EfmoUxwuJOdz+BX+zV6pv85X/tRX+ksvv" +
        "+cidfWErX1/pZcnkpdzdqos/S0VcveWQhl2FspVfJ03O50v2/bDdF1/Ilrnr7P+drsPs/o9Xc6fzDvQslEXa5WCNb3uxKbnz1+w9" +
        "Uy96qII/7VWdhgveYjwf6fYbsH8NtPbT7YcWz9oXQfSuqq/O737T6Sc/SIV38TZL+oLL9d7+vpQbVQk9+/TFWv37BH5YYcsr7unU" +
        "p7/I1VYkFC3v+rfcI9/fer6EsLTiV7fxSIbHIfoSl2AAAAEAIe00Ce7EoSVNEEKckf9v//dFelr1Iq+50qf9/khsQz67f80x6XSe" +
        "CR6C9xAhF6udLZ/6hMmgu5TH6fty03f/LTXc5F9r+dL/a3ZKXfhsulVv73fucqt/y/hKQnaS5cQjitc4jvsH1b1q3tdSu/6Ev9Kq" +
        "uHFe4uvDonSZ7eeiLykeugyf40Wjdxouo8ScqLfzpetQmt99VD1f3v5ftevUGD7s2elHp6C9hi7B+9xpJZN07nUCgUl//VewSPvl" +
        "Uca+vcxuERIJCX++i1zlPX7P9Xrq/TCXvf3ImvvV0WecckfjthDi0np/zq/lBG731vX6Uuy/XKpKvXQmK+hD1ojvwAAAARsh7jgJ" +
        "6xaFvVfmEd9zlX9he0/T/SkhwYvX9A+FxJzue1hrfdepWgXNxTrWv6XfS7ldf6KtlYXEnI5/CZQbtelA0+pjb8kJF2fQXNOXD/b1" +
        "nlZ1h7P/RFwJIZRYuBMEJsUniw0RJdbf/nS0//DZV0iq9PYP6TfPX0uo6hY4x/YlRx2ivSKnzqDzDnMV5URfO37f9MpL+svO12/+" +
        "k3w0shpV/QekYrDhzEd15N0ibRrQbRqbnV0/0qhxaBs+0H/qT3T8ELvxaLRRV3+1lYKCX3+HOWqPU4lF6SLTv9VX0pdMzv+eqf/M" +
        "yvn+4L9rR9+3/cqpfpvUSJROk++YEr7e/vpd3K++4pb6d/T106ksvfT4Xa9ynBGu/dn03/Ws"

class VideoPosterTest {
    private fun temp(name: String) = File(NSTemporaryDirectory() + NSUUID().UUIDString + name)

    @Test fun aVideoYieldsAPosterNoLargerThanTheRequestedEdge() {
        val clip = temp(".mp4").also { it.writeBytes(Base64Std.decode(CLIP_BASE64)) }
        val poster = decodeVideoPoster(clip.path, 128)
        clip.deleteIfExists()
        assertNotNull(poster)
        assertTrue(maxOf(poster.width, poster.height) <= 128)
        assertTrue(poster.width > 0 && poster.height > 0)
    }

    @Test fun aFileThatIsNotAVideoHasNoPoster() {
        val text = temp(".mp4").also { it.writeBytes("not a video".encodeToByteArray()) }
        assertNull(decodeVideoPoster(text.path, 128))
        text.deleteIfExists()
    }

    @Test fun aMissingFileHasNoPoster() {
        assertNull(decodeVideoPoster(NSTemporaryDirectory() + "missing.mp4", 128))
    }
}
