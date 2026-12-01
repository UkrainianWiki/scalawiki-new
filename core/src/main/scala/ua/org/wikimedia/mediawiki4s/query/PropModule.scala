package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** A `prop=` module as the query engine sees it. */
trait PropModule[Name <: String & Singleton, R]:
  def name: Name
  def params: Vector[(String, ParamValue)]
  def decode(page: ujson.Obj): R
  def merge(earlier: R, later: R): R

  /** Most pages one request should carry for this module; None leaves it to the multi-value limit.
    */
  def pageLimit: Option[Int] = None

  /** Continuation keys of this module that the engine does not follow: when a response's `continue`
    * holds one, the engine drops these declined keys (the module's other keys stay) and marks the
    * module finished for the rest of the batch. Empty for a module whose continuation completes its
    * pages.
    */
  def declinedContinuation: Set[String] = Set.empty
