package ua.org.wikimedia.scalawiki.model.imageinfo.c

import scala.NamedTuple.*
import upickle.default.*

object ImageInfo:
  def reader[Fields <: AnyNamedTuple](props: Props[Fields]): Reader[Fields] =
    upickle.default.reader[ujson.Value].map(v => props.build(v))
