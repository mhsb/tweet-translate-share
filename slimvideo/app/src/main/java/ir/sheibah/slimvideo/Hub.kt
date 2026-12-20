package ir.sheibah.slimvideo

import kotlinx.coroutines.flow.MutableStateFlow

/** وضعیت مشترک بین سرویس و رابط (هر دو در یک پروسه‌اند). */
object Hub {
    val run = MutableStateFlow<RunState>(RunState.Idle)
    val summary = MutableStateFlow<Summary?>(null)

    /** صفی که سرویس باید پردازش کند. */
    @Volatile
    var queue: List<Plan> = emptyList()
}
