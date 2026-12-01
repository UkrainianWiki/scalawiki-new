package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** One generated module's class built with every setter called once, as the generator writes it
  * into the examples of a snapshot set.
  *
  * @param path
  *   the module path
  * @param params
  *   `toParams` of the built class
  * @param files
  *   the names of the class's file parts, empty for a module without an `upload` parameter
  */
final case class ParamsExample(
    path: String,
    params: () => Vector[(String, ParamValue)],
    files: () => Vector[String]
)
