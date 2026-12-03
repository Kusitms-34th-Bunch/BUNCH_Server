package com.bunch.admin.domain

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional

interface AdminAccountRepository : JpaRepository<AdminAccount, Long> {
    fun findByUsername(username: String): AdminAccount?

    /** Makes the account unless one has the username, and returns 1 when it was made. */
    @Transactional
    @Modifying(flushAutomatically = true)
    @Query(
        """INSERT INTO admin_accounts (username, password_hash) VALUES (:username, :passwordHash)
            ON CONFLICT (username) DO NOTHING""",
        nativeQuery = true
    )
    fun insertIfAbsent(
        @Param("username") username: String,
        @Param("passwordHash") passwordHash: String
    ): Int
}
