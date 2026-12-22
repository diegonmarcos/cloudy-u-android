package java.io

/** #2216 S3 the java.io exceptions screen files catch, for the browser. */
open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class UnsupportedEncodingException(message: String? = null) : IOException(message)
class FileNotFoundException(message: String? = null) : IOException(message)
