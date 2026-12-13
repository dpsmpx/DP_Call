package com.dpsmpx.dpcall.call

/** Результат обработки строки DPCALL1, пришедшей извне. */
sealed interface SignalResult {
    /** Offer принят: приложение «звонит». */
    data object Ringing : SignalResult
    data object AnswerApplied : SignalResult
    /** Тихо пропущено (уже обработано, устарело и т.п.). */
    data object Ignored : SignalResult
    /** Это наш собственный сигнал. */
    data object Own : SignalResult
    data object Busy : SignalResult
    /** Answer пришёл, но мы его не ждём. */
    data object Unexpected : SignalResult
    data class Invalid(val message: String) : SignalResult
}
