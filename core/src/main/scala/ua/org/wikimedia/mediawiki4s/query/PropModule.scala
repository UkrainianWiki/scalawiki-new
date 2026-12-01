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
