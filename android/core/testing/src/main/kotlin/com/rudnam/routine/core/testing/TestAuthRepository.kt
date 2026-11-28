package com.rudnam.routine.core.testing

import com.rudnam.routine.core.data.repository.AuthRepository
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.GoogleReturn
import com.rudnam.routine.core.data.repository.SignInResult
import com.rudnam.routine.core.model.AuthOptions

/** Signing in with no server: it answers [result] and remembers what was asked. */
class TestAuthRepository : AuthRepository {
    var options = AuthOptions(google = true, demo = true, reset = true)
    var result: SignInResult = SignInResult.SignedIn
    var change: ChangeResult = ChangeResult.Saved
    val signIns = mutableListOf<Pair<String, String>>()
    val signUps = mutableListOf<Pair<String, String>>()
    val resets = mutableListOf<String>()
    val googleReturns = mutableListOf<GoogleReturn>()
    var demos = 0
    var resent = 0

    override suspend fun options() = options
    override suspend fun signIn(email: String, password: String) = result.also { signIns += email to password }
    override suspend fun signUp(email: String, password: String) = result.also { signUps += email to password }
    override suspend fun startDemo() = result.also { demos++ }
    override suspend fun forgotPassword(email: String) = change.also { resets += email }
    override fun googleSignInUrl() = "https://routine.example.com/api/auth/google?app_challenge=x"
    override suspend fun finishGoogle(back: GoogleReturn) =
        (if (back.code == null) SignInResult.GoogleFailed(back.error ?: "failed") else result).also { googleReturns += back }
    override suspend fun resendConfirmation() = change.also { resent++ }
}
