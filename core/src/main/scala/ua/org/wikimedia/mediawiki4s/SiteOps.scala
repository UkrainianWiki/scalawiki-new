package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.api.{ApiCall, Cell}
import ua.org.wikimedia.mediawiki4s.title.{SiteInfo, TitleCodec}

/** What a wiki says about itself, fetched with `meta=siteinfo` on first use and kept for the life
  * of the `Wiki`. A failed fetch keeps nothing, so the next call fetches again; two first calls
  * running at once may both fetch, and the later one is kept.
  */
final class SiteOps[F[_]] private[mediawiki4s] (wiki: Wiki[F]):

  private val cell: Cell[F, Option[(SiteInfo, TitleCodec)]] = wiki.runtime.unsafeCell(None)

  def info: F[SiteInfo] = wiki.monad.map(loaded)(_._1)

  /** Title normalisation for this wiki, built from [[info]]. */
  def titleCodec: F[TitleCodec] = wiki.monad.map(loaded)(_._2)

  private def loaded: F[(SiteInfo, TitleCodec)] =
    val monad = wiki.monad
    monad.flatMap(monad.suspend(cell.get)) {
      case Some(site) => monad.unit(site)
      case None       =>
        val fetch = modules.SiteInfo()
        val call = ApiCall(fetch.request) { response =>
          val info = fetch.decode(response)
          (info, TitleCodec(info))
        }
        monad.flatMap(wiki.call(call))(site => cell.modify(_ => (Some(site), site)))
    }
