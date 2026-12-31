package ing.ovenl.toast.text

internal enum class WrappingPass { Normal, Emergency }

internal object WrappingPolicy {
    fun allowedEnds(normalEnds: Set<Int>, emergencyEnds: Set<Int>, pass: WrappingPass): Set<Int> =
        when(pass) {
            WrappingPass.Normal -> normalEnds
            WrappingPass.Emergency -> normalEnds + emergencyEnds
        }

    fun <T : Any> firstAdmissible(normal: () -> T?, emergency: () -> T?): T? = normal() ?: emergency()
}
