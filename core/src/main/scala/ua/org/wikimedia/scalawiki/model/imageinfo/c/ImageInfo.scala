package ua.org.wikimedia.scalawiki.model.imageinfo.c

import scala.NamedTuple.*
import upickle.default.*

case class ImageInfo[Fields <: AnyNamedTuple](data: Fields)

object ImageInfo:
  def reader[Fields <: AnyNamedTuple](props: Props[Fields]): Reader[ImageInfo[Fields]] =
    upickle.default.reader[ujson.Value].map(v => ImageInfo(props.build(v)))
