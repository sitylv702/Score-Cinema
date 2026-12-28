package com.niteowltv.player
fun main(){var n=0;for(count in listOf(2,3,4,6,8,9,12))for(expanded in listOf(false,true))for(saved in listOf(null,"FIT","FILL","STRETCH","bad")){val expected=if(count==2&&!expanded&&saved in listOf("FILL","STRETCH"))saved else "FIT";check(StackedScaling.effective(saved,count,expanded).name==expected);n++};println("$n scaling policy checks passed")}
