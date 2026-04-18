package ua.org.wikimedia.scalawiki.model

type IdOpt = Long | None.type
type TitleOpt = String | None.type

case class OptionalModel[Id <: IdOpt, Title <: TitleOpt](id: Id, title: Title) {
  def withId(id: Long): OptionalModel[Long, Title] = copy(id = id)
  def withTitle(ts: String): OptionalModel[Id, String] = copy(title = ts)
}

object RevisionOptTest {

  @main def main(): Unit = {
    val idTs = OptionalModel(1L, "123")
    val id = OptionalModel(1L, None)
    val ts = OptionalModel(None, "123")

    println(s"$idTs, $id, $ts")

    assert(idTs.id == 1L)
    assert(idTs.title == "123")

    assert(id.id == 1L)
    assert(id.title.isEmpty)

    assert(ts.id.isEmpty)
    assert(ts.title == "123")
  }

}

