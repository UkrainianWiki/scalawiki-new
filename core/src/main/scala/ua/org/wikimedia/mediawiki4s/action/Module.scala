package ua.org.wikimedia.mediawiki4s.action

class Module(val name: String) {

  def fullName: String = name
}

class SubModule(name: String, val parent: Module) extends Module(name) {

  override def fullName: String = s"${parent.name}+$name"
}

object Modules {

  val Main = new Module("main")

  val ParamInfo = new Module("paraminfo")

  val Query = new Module("query")

  val CategoryMembers = new SubModule(name = "categorymembers", Query)
}
