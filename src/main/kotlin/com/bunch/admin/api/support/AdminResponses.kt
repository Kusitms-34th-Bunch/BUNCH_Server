package com.bunch.admin.api.support

import com.bunch.global.common.ApiResponse
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity

/** The answers of BUNCH Admin: a token and what was reported are not kept by a browser or a proxy. */
object AdminResponses {
    fun <T> noStore(data: T): ResponseEntity<ApiResponse<T>> =
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(ApiResponse.ok(data))
}
