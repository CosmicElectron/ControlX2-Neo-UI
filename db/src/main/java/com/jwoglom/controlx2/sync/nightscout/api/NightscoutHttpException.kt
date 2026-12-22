package com.jwoglom.controlx2.sync.nightscout.api

/** The site answered, but not with "done". */
class NightscoutHttpException(val code: Int, message: String) : Exception(message)
