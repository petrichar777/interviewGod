moduleId: 1
type: 单选
difficulty: 中等
stem: 在 Java 中，关于受检异常（Checked Exception）和非受检异常（Unchecked Exception）的说法，哪一项是正确的？
analysis: 受检异常是编译器强制处理的异常，通常表示可预期且需要调用方显式关注的失败场景，例如 IOException。非受检异常主要是 RuntimeException 及其子类，通常表示编程错误或违反前置条件，编译器不强制捕获。工程实践中，业务层会把可恢复的异常转为业务异常并在边界层统一处理。理解两类异常的差异，有助于合理设计方法签名和错误传播策略，避免“全都 throws Exception”导致的可维护性下降。
tags: Java,异常处理,CheckedException,RuntimeException
status: 0
answer: A
options:
- A. 受检异常必须显式捕获或在方法签名中声明抛出（正确）
- B. 非受检异常必须在编译期声明 throws
- C. Error 属于受检异常的一种
- D. RuntimeException 属于受检异常

---

moduleId: 1
type: 多选
difficulty: 困难
stem: 关于 try-with-resources 的说法，哪些是正确的？
analysis: try-with-resources 是 Java 7 引入的资源管理语法糖，要求资源实现 AutoCloseable。其核心价值在于减少 finally 里手动 close 的样板代码，并自动处理多资源关闭顺序。多个资源会按“声明逆序”关闭；若主流程和 close 同时抛异常，close 抛出的异常会作为 suppressed 异常附加到主异常上。正确理解 suppressed 机制，可以在日志排查时定位真正的首因异常，而不是被后续关闭异常误导。
tags: Java,异常处理,try-with-resources,AutoCloseable
status: 0
answer: A,B,D
options:
- A. 资源必须实现 AutoCloseable 接口（正确）
- B. 多个资源会按声明逆序关闭（正确）
- C. close() 抛出的异常会覆盖主异常且主异常一定丢失
- D. close() 抛出的异常可能作为 suppressed 异常被保留（正确）

---

moduleId: 1
type: 单选
difficulty: 困难
stem: 在 finally 代码块中使用 return，会导致什么后果？
analysis: finally 中的 return 会覆盖 try 或 catch 中原本的返回值与异常传播路径，这是非常危险的写法。即便 try 中抛出了异常，finally return 也可能使异常被“吞掉”，导致上层看不到错误。代码审查中通常将此视为高风险反模式。正确做法是 finally 仅用于清理动作，不参与业务返回决策。
tags: Java,异常处理,finally,反模式
status: 0
answer: C
options:
- A. 不会影响 try/catch 的返回值和异常传播
- B. 仅在 JDK8 以前有影响，JDK8+ 无影响
- C. 可能覆盖原返回值并吞掉异常，属于高风险写法（正确）
- D. 编译器会报错，不允许在 finally 中 return

---

moduleId: 1
type: 判断
difficulty: 简单
stem: 自定义异常类如果继承 RuntimeException，则调用方在编译期不被强制捕获。
analysis: RuntimeException 体系属于非受检异常。编译器不会要求调用方必须 try-catch 或 throws。很多业务系统会让 BusinessException 继承 RuntimeException，以减少签名污染并由全局异常处理器统一返回错误码和提示。虽然不强制捕获，但仍应在边界层（Controller/Filter）统一处理，避免异常直出造成接口不稳定。
tags: Java,异常处理,自定义异常,RuntimeException
status: 0
answer: T
options:
- T. 正确（正确）
- F. 错误

---

moduleId: 1
type: 多选
difficulty: 中等
stem: 以下哪些场景更适合抛出 IllegalArgumentException？
analysis: IllegalArgumentException 语义是“调用方参数非法”，适用于前置条件校验失败。它强调问题在入参而非系统状态，利于调用方快速修正请求。对于资源不存在场景，更常见的是自定义 NotFound 业务异常；对于并发状态冲突可用 IllegalStateException 或业务冲突异常。异常语义清晰会直接提升系统可观测性和 API 可用性。
tags: Java,异常处理,IllegalArgumentException,参数校验
status: 0
answer: A,C
options:
- A. 方法要求分页 size>0，但收到 size=0（正确）
- B. 数据库连接池耗尽，无法获取连接
- C. 用户年龄字段要求 0~150，却传入 -3（正确）
- D. 订单已支付后重复支付的状态冲突

---

moduleId: 1
type: 单选
difficulty: 中等
stem: 当 catch 到异常后需要保留原始调用栈并转换为业务异常，推荐做法是？
analysis: 推荐使用“异常包装”，即在新异常中传入 cause，例如 new BusinessException("xxx", ex)。这样既能向上层暴露业务语义，也不会丢失根因堆栈。仅打印日志后抛新异常而不带 cause，会让问题定位成本陡增。生产故障排查时，完整调用链比表面报错文案更关键。
tags: Java,异常处理,异常包装,cause
status: 0
answer: B
options:
- A. 直接抛出 new BusinessException("失败")，不传原异常
- B. 抛出 new BusinessException("失败", ex) 保留 cause（正确）
- C. 吃掉异常并返回 null
- D. 在 catch 中 System.out.println 后继续执行

---

moduleId: 1
type: 判断
difficulty: 中等
stem: 在同一个 try 语句中，应该先 catch 父类异常，再 catch 子类异常。
analysis: catch 块匹配遵循从上到下。若先写父类异常，子类 catch 会变成不可达代码并导致编译错误。正确顺序是先子类后父类，以保证更具体的异常有机会被定向处理。这个规则在多异常分支中非常常见，也是面试高频点。
tags: Java,异常处理,catch顺序
status: 0
answer: F
options:
- T. 正确
- F. 错误（正确）

---

moduleId: 1
type: 单选
difficulty: 困难
stem: 关于异常日志记录的最佳实践，哪项更合理？
analysis: 异常通常应在“边界层”统一记录一次，避免同一异常在多层重复打印造成日志污染。日志中应包含上下文关键字段（如 userId、requestId、bizId）与完整堆栈。对于预期内业务失败可降级为 warn 并返回可理解错误。重复记录、只打 message 不打 stackTrace，都会降低问题定位效率。
tags: Java,异常处理,日志,可观测性
status: 0
answer: D
options:
- A. 每层 catch 都打印 error，打印越多越好
- B. 只打印 ex.getMessage()，避免日志太长
- C. 任何异常都不记录，交给前端提示
- D. 边界层统一记录并带上下文与堆栈，避免重复记录（正确）

---

moduleId: 2
type: 单选
difficulty: 中等
stem: 下列关于线程创建方式的说法，哪项正确？
analysis: 线程创建常见有 Thread、Runnable、Callable+FutureTask、线程池。面向生产环境，应优先使用线程池而不是频繁 new Thread，原因是线程创建/销毁成本高且难以统一治理。Callable 能返回结果并抛出受检异常，适合有返回值任务。理解各方式差异有助于选择最合适的并发模型。
tags: Java,多线程,线程池,Callable
status: 0
answer: C
options:
- A. Runnable 的 run() 可以直接声明抛出受检异常给调用方
- B. new Thread() 是高并发下最推荐方案
- C. Callable 可以有返回值，并通过 Future 获取结果（正确）
- D. FutureTask 不能与线程池配合使用

---

moduleId: 2
type: 多选
difficulty: 困难
stem: 关于 synchronized 与 ReentrantLock，哪些说法是正确的？
analysis: synchronized 是 JVM 内置监视器锁，语法简洁且支持自动释放；ReentrantLock 是显式锁，功能更丰富，如可中断、公平锁、tryLock 超时。两者都支持可重入，但使用显式锁时必须在 finally 中 unlock。高竞争场景下是否更快取决于具体 JDK 实现与业务模型，不能绝对化。面试回答应强调语义能力差异而非片面性能结论。
tags: Java,多线程,synchronized,ReentrantLock
status: 0
answer: A,B,D
options:
- A. ReentrantLock 支持 tryLock 与可中断获取锁（正确）
- B. synchronized 由 JVM 层面保证异常退出时释放监视器（正确）
- C. ReentrantLock 不支持重入
- D. 使用 ReentrantLock 时通常应在 finally 中 unlock（正确）

---

moduleId: 2
type: 判断
difficulty: 简单
stem: volatile 可以保证复合操作（如 i++）的原子性。
analysis: volatile 的语义是可见性和一定的有序性保障，不提供复合读改写操作的原子性。i++ 包含读、加、写三个步骤，在并发下会发生竞态。需要原子递增应使用 AtomicInteger 或加锁。这个点是 Java 内存模型的基础考点。
tags: Java,多线程,volatile,原子性
status: 0
answer: F
options:
- T. 正确
- F. 错误（正确）

---

moduleId: 2
type: 单选
difficulty: 中等
stem: 线程池参数中，哪个队列策略最容易导致任务堆积并最终 OOM？
analysis: 无界队列（如默认 LinkedBlockingQueue）在任务生产速度持续高于消费速度时会无限增长，最终触发内存问题。很多线上事故源于错误默认配置。生产环境应结合业务容量设置有界队列、合理拒绝策略与监控告警。线程池不是越大越好，而是要可预测、可治理。
tags: Java,多线程,线程池,OOM
status: 0
answer: B
options:
- A. SynchronousQueue
- B. 无界 LinkedBlockingQueue（正确）
- C. ArrayBlockingQueue(1000)
- D. DelayQueue

---

moduleId: 2
type: 多选
difficulty: 困难
stem: 以下哪些操作会释放当前线程持有的对象监视器锁？
analysis: 对象监视器锁与 synchronized 绑定。线程退出 synchronized 块（正常结束或异常结束）时会释放锁；调用 wait() 会释放当前对象监视器并进入等待队列。sleep() 和 yield() 不会释放监视器锁，这是常见误区。掌握这些细节对分析死锁与线程阻塞问题至关重要。
tags: Java,多线程,监视器锁,wait
status: 0
answer: A,C
options:
- A. 退出 synchronized 代码块（正确）
- B. 在 synchronized 中调用 Thread.sleep()
- C. 在 synchronized 中调用 wait()（正确）
- D. 调用 Thread.yield()

---

moduleId: 2
type: 单选
difficulty: 困难
stem: CompletableFuture 中，thenApply 与 thenCompose 的主要区别是？
analysis: thenApply 适用于“同步转换”，将上一步结果映射为普通值；thenCompose 用于“异步扁平化”，把上一步结果映射为另一个 CompletionStage 并展开。错误使用 thenApply 包裹异步调用会得到嵌套 Future，增加调用复杂度。实际工程中要根据是否返回异步任务来选择 API。
tags: Java,多线程,CompletableFuture
status: 0
answer: D
options:
- A. thenApply 只能用于无返回值任务
- B. thenCompose 不能处理异常
- C. 两者完全等价，仅命名不同
- D. thenCompose 用于把返回 CompletionStage 的异步链“拍平”（正确）

---

moduleId: 2
type: 判断
difficulty: 中等
stem: 调用线程的 interrupt() 后，目标线程一定会立即停止执行。
analysis: interrupt 只是“中断标记”机制，不等于强制终止。目标线程是否停止取决于其是否检查中断状态、是否处于可中断阻塞点，以及代码是否正确处理中断异常。忽略中断会导致线程无法优雅退出。正确实践是在循环任务中定期检查中断并进行资源清理。
tags: Java,多线程,中断机制
status: 0
answer: F
options:
- T. 正确
- F. 错误（正确）

---

moduleId: 2
type: 多选
difficulty: 中等
stem: 关于死锁排查与预防，哪些做法是合理的？
analysis: 死锁通常来自循环等待、资源占有不释放、锁顺序不一致。预防上应统一锁顺序、缩小锁粒度、减少嵌套锁。排查时可使用 jstack 查看 BLOCKED 线程与锁依赖链。高阶方案包括 tryLock 超时与资源层级设计。能从“机制+工具+规范”三个维度回答，会显著提高面试表现。
tags: Java,多线程,死锁,jstack
status: 0
answer: A,C,D
options:
- A. 统一多把锁的获取顺序（正确）
- B. 增加更多 synchronized 块，保证“更安全”
- C. 使用 jstack 分析线程阻塞和锁依赖关系（正确）
- D. 使用 tryLock + 超时避免无限等待（正确）

---

moduleId: 3
type: 单选
difficulty: 中等
stem: 关于 ArrayList 与 LinkedList 的说法，哪项更准确？
analysis: ArrayList 底层是动态数组，随机访问 O(1)；LinkedList 是双向链表，随机访问 O(n)。很多人误以为 LinkedList 插入总比 ArrayList 快，实际上在需要定位位置时，链表同样要遍历。若场景以读多写少、随机访问为主，ArrayList 通常更优。性能结论必须基于访问模式与数据规模。
tags: Java,集合框架,ArrayList,LinkedList
status: 0
answer: B
options:
- A. LinkedList 随机访问性能通常优于 ArrayList
- B. ArrayList 随机访问通常更快（正确）
- C. ArrayList 不支持自动扩容
- D. LinkedList 底层是红黑树

---

moduleId: 3
type: 多选
difficulty: 困难
stem: HashMap 在 JDK8 中，为降低哈希冲突影响做了哪些关键优化？
analysis: JDK8 的 HashMap 在链表过长且容量达到阈值时会树化为红黑树，查找复杂度可从 O(n) 优化到 O(logn)。同时扩容迁移引入了“高位拆分”策略，利用 oldCap 位判断元素去向，减少重新计算成本。哈希扰动函数也用于提升低位分布。回答这题时应强调“何时树化、何时反树化”与阈值条件。
tags: Java,集合框架,HashMap,JDK8
status: 0
answer: A,B,D
options:
- A. 链表长度达到阈值时可能树化为红黑树（正确）
- B. 扩容迁移利用高位位运算拆分桶（正确）
- C. 冲突时总是改为跳表结构
- D. 使用扰动函数改善哈希分布（正确）

---

moduleId: 3
type: 判断
difficulty: 中等
stem: HashMap 是线程安全的，适合在并发写场景直接使用。
analysis: HashMap 不是线程安全容器，并发写入可能导致数据覆盖、结构不一致甚至历史版本中的死循环问题。并发场景应优先使用 ConcurrentHashMap 或在外层加锁。即使只读场景也要确保发布安全。该题考察的是容器语义与并发边界意识。
tags: Java,集合框架,HashMap,并发
status: 0
answer: F
options:
- T. 正确
- F. 错误（正确）

---

moduleId: 3
type: 单选
difficulty: 困难
stem: TreeMap 的键排序依据是什么？
analysis: TreeMap 基于红黑树实现，键排序由 Comparator 或键的自然顺序（Comparable）决定。若键既未实现 Comparable 又未提供 Comparator，在插入时会抛出 ClassCastException。使用 TreeMap 时必须确保比较规则自反、传递且与 equals 一致性可控。否则会出现“看似不同键被覆盖”的隐蔽 bug。
tags: Java,集合框架,TreeMap,Comparator
status: 0
answer: C
options:
- A. 按键的 hashCode 大小排序
- B. 按插入顺序排序
- C. 按 Comparator 或键的自然顺序排序（正确）
- D. 按值对象大小排序

---

moduleId: 3
type: 多选
difficulty: 中等
stem: 关于 Set 接口实现类的特性，哪些说法正确？
analysis: HashSet 基于 HashMap，元素无序且允许一个 null。LinkedHashSet 在 HashSet 基础上维护双向链表，保留插入顺序。TreeSet 基于有序结构，按比较规则排序且通常不允许 null（取决于比较器实现，默认自然顺序下会抛异常）。选择 Set 时应基于“有序需求、查询性能、内存开销”综合权衡。
tags: Java,集合框架,Set,HashSet,TreeSet
status: 0
answer: A,B,D
options:
- A. LinkedHashSet 可以保持插入顺序（正确）
- B. HashSet 底层依赖 HashMap（正确）
- C. TreeSet 按插入先后顺序排序
- D. TreeSet 通常依赖元素可比较性或提供比较器（正确）

---

moduleId: 3
type: 判断
difficulty: 中等
stem: ConcurrentHashMap 的 size() 在高并发下严格实时且绝对精确。
analysis: 在并发更新下，ConcurrentHashMap 为了性能通常无法保证 size 始终是强实时精确值。JDK 会通过计数器和重试等机制给出近似或最终一致结果。对强一致统计需求应在业务层引入额外同步机制。这个点体现“并发容器在性能与一致性间的取舍”。
tags: Java,集合框架,ConcurrentHashMap,size
status: 0
answer: F
options:
- T. 正确
- F. 错误（正确）

---

moduleId: 3
type: 单选
difficulty: 困难
stem: 在遍历集合时需要删除当前元素，哪种方式最安全？
analysis: 在 foreach 中直接调用集合 remove 容易触发 ConcurrentModificationException（快速失败机制）。推荐使用 Iterator 并调用 iterator.remove()，由迭代器维护结构修改一致性。并发场景下还需考虑容器本身线程安全和弱一致迭代语义。正确删除方式是集合题常见陷阱点。
tags: Java,集合框架,Iterator,ConcurrentModificationException
status: 0
answer: A
options:
- A. 使用 Iterator 遍历并调用 iterator.remove()（正确）
- B. 在 foreach 中直接 list.remove(item)
- C. 捕获 ConcurrentModificationException 后继续删
- D. 先 toString 再按字符串删除

---

moduleId: 3
type: 多选
difficulty: 困难
stem: 关于 CopyOnWriteArrayList 的适用场景，哪些说法更合理？
analysis: CopyOnWriteArrayList 在写操作时复制底层数组，读操作几乎无锁，适合“读多写少”。其迭代器是快照语义，不受后续修改影响但可能读到旧数据。写频繁时复制成本和内存开销都很高，不适合高写压。面试中要体现你能根据读写比和一致性要求选择容器，而不是“看到并发就用 COW”。
tags: Java,集合框架,CopyOnWriteArrayList,并发容器
status: 0
answer: A,B,D
options:
- A. 读多写少场景较合适（正确）
- B. 迭代器读取的是快照视图（正确）
- C. 高频写入场景最优
- D. 写操作有数组复制成本（正确）

---
