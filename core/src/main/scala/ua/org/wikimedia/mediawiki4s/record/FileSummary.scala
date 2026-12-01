package ua.org.wikimedia.mediawiki4s.record

import ua.org.wikimedia.mediawiki4s.title.Title

/** A file as a whole, as opposed to one of its versions. `first` is the original upload. */
final case class FileSummary(
    file: Title,
    pageId: Option[Long] = None,
    fileId: Option[Long] = None,
    first: Option[FileVersionRecord] = None,
    latest: Option[FileVersionRecord] = None,
    versions: Option[Int] = None
)

object FileSummary:

  /** From every version of one file, in any order; None for an empty list. `first` and `latest` are
    * chosen among the versions that have a timestamp, and are `None` when none has.
    */
  def fromVersions(
      file: Title,
      versions: Seq[FileVersionRecord],
      pageId: Option[Long] = None
  ): Option[FileSummary] =
    Option.when(versions.nonEmpty) {
      val dated = versions.flatMap(v => v.timestamp.map(_ -> v))
      FileSummary(
        file,
        pageId = pageId,
        first = Option.when(dated.nonEmpty)(dated.minBy(_._1)._2),
        latest = Option.when(dated.nonEmpty)(dated.maxBy(_._1)._2),
        versions = Some(versions.size)
      )
    }
