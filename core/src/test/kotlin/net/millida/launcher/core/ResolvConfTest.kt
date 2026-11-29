package net.millida.launcher.core

import net.millida.launcher.core.runtime.ResolvConf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Игра ищет SRV-запись сервера через JNDI DNS, а он берёт DNS из resolv.conf, которого
 * на Android нет. Без файла домен вида play.litchimc.fun (только SRV, без A) не открывался
 * в мобильном лаунчере, хотя на ПК работал. Таблица «DNS телефона -> файл».
 */
class ResolvConfTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `DNS телефона идут первыми, публичные остаются запасом`() {
        data class Case(val system: List<String>, val expected: List<String>, val why: String)

        val cases = listOf(
            Case(emptyList(), listOf("1.1.1.1", "8.8.8.8"), "телефон не отдал DNS — без запасных SRV не найдётся вовсе"),
            Case(listOf("192.168.1.1"), listOf("192.168.1.1", "1.1.1.1", "8.8.8.8"), "DNS роутера первым: в сетях, где публичные режут, работает только он"),
            Case(listOf("/10.0.0.1"), listOf("10.0.0.1", "1.1.1.1", "8.8.8.8"), "InetAddress.toString даёт косую черту — в файл она не попадает"),
            Case(listOf("8.8.8.8", "8.8.8.8"), listOf("8.8.8.8", "1.1.1.1"), "повтор не множит строки"),
            Case(listOf("fe80::1%wlan0", "2001:4860:4860::8888"), listOf("2001:4860:4860::8888", "1.1.1.1", "8.8.8.8"), "адрес с областью и link-local резолвер JDK не разберёт"),
            Case(listOf("1.1.1.1\nnameserver 6.6.6.6"), listOf("1.1.1.1", "8.8.8.8"), "перевод строки не дописывает свой сервер"),
        )
        for (case in cases) {
            val expected = case.expected.joinToString(separator = "") { "nameserver $it\n" }
            assertEquals(case.why, expected, ResolvConf.render(case.system))
        }
    }

    @Test
    fun `файл пишется целиком и аргумент указывает на него`() {
        val dir = temp.newFolder("net")
        val file = ResolvConf.write(dir, listOf("192.168.1.1"))
        ResolvConf.write(dir, emptyList())

        assertEquals("повторная запись заменяет файл, а не дописывает", "nameserver 1.1.1.1\nnameserver 8.8.8.8\n", file.readText())
        assertEquals("рантайм читает путь только из этого свойства", "-Dext.net.resolvPath=${file.absolutePath}", ResolvConf.argument(file))
    }
}
