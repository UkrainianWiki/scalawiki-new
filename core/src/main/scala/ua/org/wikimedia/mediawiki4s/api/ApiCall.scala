package ua.org.wikimedia.mediawiki4s.api

trait ApiCall[+R]:
  def request: ApiRequest
  def decode(response: ApiResponse): R

object ApiCall:
  /** `request` is evaluated on every access. */
  def apply[R](request: => ApiRequest)(decode: ApiResponse => R): ApiCall[R] =
    val build = () => request
    val read = decode
    new ApiCall[R]:
      def request: ApiRequest = build()
      def decode(response: ApiResponse): R = read(response)

trait PagedCall[+A]:
  def request: ApiRequest
  def decodeBatch(response: ApiResponse): Vector[A]

object PagedCall:
  /** `request` is evaluated on every access. */
  def apply[A](request: => ApiRequest)(decodeBatch: ApiResponse => Vector[A]): PagedCall[A] =
    val build = () => request
    val read = decodeBatch
    new PagedCall[A]:
      def request: ApiRequest = build()
      def decodeBatch(response: ApiResponse): Vector[A] = read(response)
