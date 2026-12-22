package com.jwoglom.controlx2.sync.nightscout

import com.jwoglom.controlx2.sync.nightscout.api.NightscoutAuthException
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutHttpException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal const val NIGHTSCOUT_SECRET_REFUSED = "The site refused the API secret. Check that it is typed exactly as on the site."

/** What went wrong with an upload, and what to do about it. The error itself goes to the log. */
fun nightscoutFailureWords(e: Throwable?): String = when {
    e is NightscoutAuthException -> NIGHTSCOUT_SECRET_REFUSED
    e is NightscoutHttpException && e.code == 404 -> "There is no Nightscout site at this address. Check the address."
    e is NightscoutHttpException && e.code >= 500 -> "The site has a problem of its own. The upload is tried again by itself."
    e is NightscoutHttpException -> "The site did not take the data. The upload is tried again by itself."
    e is UnknownHostException -> "The site was not found. Check the phone's internet and the address."
    e is SocketTimeoutException -> "The site did not answer. The upload is tried again by itself."
    e is SSLException -> "There is no secure connection to the site. Check the address."
    e is IOException -> "The site could not be reached. Check the phone's internet and the address."
    else -> "The upload did not work. It is tried again by itself."
}
