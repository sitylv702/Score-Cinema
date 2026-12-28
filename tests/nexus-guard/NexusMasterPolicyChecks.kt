package com.niteowltv.ondemand

fun main() {
  var checks=0
  for (master in listOf(false,true))
    for (onDemand in listOf(false,true))
      for (live in listOf(false,true))
        for (playback in listOf(false,true)) {
          val expectedOperational=master&&onDemand&&!live
          val expectedWorker=expectedOperational&&!playback
          check(NexusMasterPolicy.mayOperate(master,onDemand,live)==expectedOperational)
          check(NexusMasterPolicy.mayRun(master,onDemand,live,playback)==expectedWorker)
          checks+=2
        }
  println("PASS: $checks On Demand-only and Live TV priority policy checks")
}
