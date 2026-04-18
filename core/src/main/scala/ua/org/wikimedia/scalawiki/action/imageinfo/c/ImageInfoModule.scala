package ua.org.wikimedia.scalawiki.action.imageinfo.c

import scala.NamedTuple.*
import upickle.default.*
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.imageinfo.c.*
import ua.org.wikimedia.scalawiki.action.imageinfo.{buildImageInfoUrl, extractImageInfos}

trait ImageInfoModule[F[_]] extends Site with HttpClient[F]:

  def imageInfo[Fields <: AnyNamedTuple](
    titles: Seq[String],
    props:  Props[Fields],
    limit:  Int = 50
  ): F[List[ImageInfo[Fields]]] =
    val iiReader = ImageInfo.reader(props)
    given Reader[List[ImageInfo[Fields]]] = reader[ujson.Value].map { v =>
      extractImageInfos(v).map(_.transform(iiReader))
    }
    get[List[ImageInfo[Fields]]](buildImageInfoUrl(this, titles, props.iipropStr, limit))
