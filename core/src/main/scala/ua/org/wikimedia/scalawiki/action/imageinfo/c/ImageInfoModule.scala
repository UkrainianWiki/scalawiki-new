package ua.org.wikimedia.scalawiki.action.imageinfo.c

import scala.NamedTuple.*
import upickle.default.*
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.imageinfo.c.*
import ua.org.wikimedia.scalawiki.action.imageinfo.{buildImageInfoUrl, extractImageInfos}

trait ImageInfoModule[F[_]] extends Site with HttpClient[F]:

  def imageInfo[ImageInfo <: AnyNamedTuple](
      titles: Seq[String],
      props: Props[ImageInfo],
      limit: Int = 50
  ): F[List[ImageInfo]] =
    val iiReader = ImageInfo.reader(props)
    given Reader[List[ImageInfo]] = reader[ujson.Value].map { v =>
      extractImageInfos(v).map(_.transform(iiReader))
    }
    get[List[ImageInfo]](buildImageInfoUrl(this, titles, props.iipropStr, limit))
