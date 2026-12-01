package ua.org.wikimedia.mediawiki4s.api

import ua.org.wikimedia.mediawiki4s.ApiMessage

/** Every key of the response's top-level `continue` object, fed back unchanged. */
opaque type Continuation = Map[String, String]

object Continuation:
  def apply(params: Map[String, String]): Continuation = params

  /** Strings as they are, anything else as ujson writes it. */
  private[mediawiki4s] def fromJson(value: ujson.Value): Continuation =
    value.obj.iterator.map { case (key, v) =>
      key -> (v match
        case ujson.Str(s) => s
        case other        => ujson.write(other))
    }.toMap

  extension (c: Continuation) def params: Map[String, String] = c

final case class ApiResponse(
    body: ujson.Value,
    warnings: List[ApiMessage],
    continuation: Option[Continuation],
    batchComplete: Boolean
)
