package app.bliss.mobile

import android.app.Activity
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import org.json.JSONObject

/** The person closed the passkey sheet: say nothing. */
internal class PasskeyCancelled : Exception()
/** No Bliss passkey is saved on this phone or in its password manager. */
internal class NoPasskey : Exception()

/**
 * Android's Credential Manager speaks the same WebAuthn JSON as browsers, so the server's
 * options go in as they are and the phone's answer goes back with the challenge id added.
 * The server accepts the answer because chat.sirajudheen.dev/.well-known/assetlinks.json
 * names this app's signing key.
 */
internal object Passkeys {
    suspend fun signIn(activity: Activity, options: JSONObject): JSONObject = try {
        val result = CredentialManager.create(activity).getCredential(activity,
            GetCredentialRequest(listOf(GetPublicKeyCredentialOption(options.toString()))))
        val credential = result.credential as? PublicKeyCredential ?: throw NoPasskey()
        JSONObject(credential.authenticationResponseJson)
    } catch (_: GetCredentialCancellationException) { throw PasskeyCancelled() }
    catch (_: NoCredentialException) { throw NoPasskey() }

    suspend fun create(activity: Activity, options: JSONObject): JSONObject = try {
        val result = CredentialManager.create(activity).createCredential(activity,
            CreatePublicKeyCredentialRequest(options.toString())) as CreatePublicKeyCredentialResponse
        JSONObject(result.registrationResponseJson)
    } catch (_: CreateCredentialCancellationException) { throw PasskeyCancelled() }
}
