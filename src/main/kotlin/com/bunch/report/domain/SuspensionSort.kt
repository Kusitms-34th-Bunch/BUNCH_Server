package com.bunch.report.domain

/** The order of a list of suspensions (admin specification 9.2.3 logic 4). */
enum class SuspensionSort {
    LATEST,

    /** Of those suspended now only: the one that ends first, and those for good last. */
    RELEASE_SOON
}
