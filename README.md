# Гонка, которую ты докажешь

Сделайте свою копию репозитория. Откройте корневой проект в IntelliJ IDEA и выберите JDK 25 для Gradle. [Условие и критерии сдачи](ASSIGNMENT.md).

| Команда в PowerShell | Что запускается |
| --- | --- |
| `.\gradlew.bat build` | Сборка, последовательный пример для обеих версий индексатора и проверка запуска Lincheck. |
| `.\gradlew.bat :proof:raceProof -Pkfd.target=given` | Ваш конкурентный тест для исходной версии. |
| `.\gradlew.bat :proof:raceProof -Pkfd.target=fixed` | Тот же тест для исправленной версии. |

В Linux и macOS используйте `./gradlew` вместо `.\gradlew.bat`. Для первой сборки нужен доступ к репозиториям зависимостей. Обе версии индексатора в шаблоне одинаковы. Первоначальная сборка должна пройти. Специализированная проверка `raceProof` содержит заготовку для вашего сценария и при первом запуске остановится на ней.

---

## Отчёт

1. **Дефект.** Дайте ссылки на стартовый коммит и строки исходника. Запишите ожидаемую статистику для вашего примера и покажите в трассе, где результат расходится с ожиданием. 

Входные данные: ("doc.pdf", 5) и ("image.jpg", 500)
Ожидаемый результат: totalLines = 505L, filesByExtension = {"pdf": 2, "jpg": 1}
Фактический результат: totalLines = 500L, filesByExtension = {"pdf": 2, "jpg": 1}

В полученной трассе Lincheck зафиксировано потерянное обновление поля totalLines:
- В столбце Thread 2 при вызове `indexer.record("image.jpg", 500)` выполняется `чтение totalLines ➜ 0`, 
после чего сразу происходит переключение контекста (switch)
- Управление переходит к Thread 1, который выполняет `$indexer.record("doc.pdf", 5)` и записывает в `totalLines` значение `5`
- Затем управление возвращается в Thread 2, который завершает операцию `totalLines = 500` на основе прочитанного ранее нуля, перезаписывая результат первого потока
- В результате `indexer.snapshot()` возвращает `(500, {pdf=1, jpg=1})` вместо ожидаемых `(505, {pdf=1, jpg=1})`, 
в то время как словарь `filesByExtension` остаётся консистентным благодаря синхронизации (`MONITORENTER` / `MONITOREXIT`)

---

2. **Исправление.** Дайте ссылку на изменённые строки и объясните гарантию, которую они обеспечивают

[Измененные строки для fixed indexer](fixed/src/main/kotlin/lab/fixed/Indexer.kt#L8-L20)

Общий приватный лок в fixed.Indexer гарантирует атомарность обновления totalLines и filesByExtension вместе 
и получение строго согласованного снимка без состояния гонки и частичных чтений

---

3. **Проверки.** Приложите первую трассу, две строки `RACE-PROOF` и ссылки на успешные запуски `ci` и `race-proof`

**Первая трасса для given/:**
```console
  | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
    |                         Main Thread                          |             Thread 1             |                                  Thread 2                                  |
    | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
    | $indexerBuilder.createIndexer(): IndexerBuilder$1$1          |                                  |                                                                            |
    | thread(block = Lambda#2): Thread#1                           |                                  |                                                                            |
    | thread(block = Lambda#3): Thread#2                           |                                  |                                                                            |
    | switch (reason: waiting for Thread 1 to finish)              |                                  |                                                                            |
    |                                                              |                                  | run()                                                                      |
    |                                                              |                                  |   $record2.getFirst(): "image.pdf"                                         |
    |                                                              |                                  |   $record2.getSecond(): 500                                                |
    |                                                              |                                  |   $indexer.record("image.pdf", 500)                                        |
    |                                                              |                                  |     $indexer.record("image.pdf", 500)                                      |
    |                                                              |                                  |       totalLines ➜ 0                                                       |
    |                                                              |                                  |       switch                                                               |
    |                                                              | run()                            |                                                                            |
    |                                                              |   $record1.getFirst(): "doc.pdf" |                                                                            |
    |                                                              |   $record1.getSecond(): 5        |                                                                            |
    |                                                              |   $indexer.record("doc.pdf", 5)  |                                                                            |
    |                                                              |                                  |       totalLines = 500                                                     |
    |                                                              |                                  |       StringsKt.substringAfterLast("image.pdf", '.', null, 2, null): "pdf" |
    |                                                              |                                  |       MONITORENTER                                                         |
    |                                                              |                                  |       filesByExtension.getOrDefault("pdf", 0): 1                           |
    |                                                              |                                  |       filesByExtension.put("pdf", 2): 1                                    |
    |                                                              |                                  |       MONITOREXIT                                                          |
    | Thread#1.join()                                              |                                  |                                                                            |
    | Thread#2.join()                                              |                                  |                                                                            |
    | indexer.snapshot(): (500, SingletonMap#1)                    |                                  |                                                                            |
    | actualSnapshot.getFirst(): 500                               |                                  |                                                                            |
    | assertEquals(505, 500, Lambda#4): threw AssertionFailedError |                                  |                                                                            |
    | ----------------------------------------------------------------------
   ```
Для fixed/ трассы не существует, так как ошибок нет

``RACE-PROOF: 100/100 runs failed on given/``
``RACE-PROOF: 0/100 runs failed on fixed/``

[Успешный запуск `ci` для fixed](https://github.com/eeshvaleva-collab/race-lab/actions/runs/48817738508)

[Успешный запуск `race-proof` для fixed](https://github.com/eeshvaleva-collab/race-lab/actions/workflows/race-proof.yml)

---

4. **Замеры.** Укажите JDK, ОС, процессор, число доступных ядер, единицы измерения, прогрев, отдельные результаты, медианы и разброс для трёх конфигураций. Сформулируйте вывод о цене исправления и масштабировании. [Запись о выборе решения](docs/adr-001-concurrency.md).

#### measurements

```text
Условия:
JDK:  25.0.4.1 OS:
CPU(s): 16
Model name: AMD Ryzen 7 8845HS w/ Radeon 780M Graph
OS: Linux 7.0.0-44-generic x86_64

Вход: 200 000 элементов, SEED=42; генерация вне замера.
Прогрев: 5 запусков; далее 10 измерений, мс:

given/, 8 потоков: 29 27 26 30 27 27 28 28 29 28 (мс); медиана: 28.0 мс
fixed/, 8 потоков: 25 25 25 27 26 26 27 25 26 28 (мс); медиана: 26.0 мс
fixed/, 1 thread: 10 10 13 10 9 10 9 9 9 10 (мс); медиана: 10.0 ms


Изменение времени: ≈ -7.1%
В этой серии fixed/ быстрее

Масштабирование fixed/: t_1 / t_8 = 0.38
```
