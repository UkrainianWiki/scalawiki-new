package ua.org.wikimedia.scalawiki.action.imageinfo.b

import upickle.default.*
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.imageinfo.b.*
import ua.org.wikimedia.scalawiki.action.imageinfo.{buildImageInfoUrl, extractImageInfos}

trait ImageInfoModule[F[_]] extends Site with HttpClient[F]:

  def imageInfo[S <: Tuple](
    titles: Seq[String],
    props:  Props[S],
    limit:  Int = 50
  ): F[List[ImageInfo[S]]] =
    val iiReader = ImageInfo.reader(props)
    given Reader[List[ImageInfo[S]]] = reader[ujson.Value].map { v =>
      extractImageInfos(v).map(_.transform(iiReader))
    }
    get[List[ImageInfo[S]]](buildImageInfoUrl(this, titles, props.iipropStr, limit))
