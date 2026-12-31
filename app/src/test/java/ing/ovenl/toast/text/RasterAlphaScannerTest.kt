package ing.ovenl.toast.text

import org.junit.Assert.*
import org.junit.Test

class RasterAlphaScannerTest {
    @Test fun nonzero_alpha_defines_inclusive_pixel_bounds_in_virtual_probe_coordinates() {
        val width=7
        val pixels=IntArray(width*3)
        pixels[1]=0x01000000 // Even the faintest nonzero alpha counts.
        pixels[2*width+5]=0xff000000.toInt()
        pixels[2*width+6]=0x00ffffff // RGB without alpha is not ink.
        val scan=RasterAlphaScanner(width,300)
        scan.scanStrip(256,3) { target,y,rows ->
            pixels.copyInto(target,0,y*width,(y+rows)*width)
        }
        assertEquals(listOf(1,256,5,258),bounds(scan))
    }

    @Test fun full_strip_reads_sixteen_bounded_blocks_instead_of_each_row() {
        val width=8192
        val scan=RasterAlphaScanner(width,8192)
        val reads=mutableListOf<Pair<Int,Int>>()
        var reused: IntArray?=null
        scan.scanStrip(0,256) { target,y,rows ->
            assertTrue("Scratch storage must stay at or below 512 KiB",target.size*4<=524_288)
            if(reused==null) reused=target else assertSame(reused,target)
            reads+=y to rows
            target.fill(0)
        }
        assertEquals((0 until 256 step 16).map { it to 16 },reads)
        assertEquals(listOf(width,8192,-1,-1),bounds(scan))
    }

    @Test fun every_pixel_including_block_boundaries_and_partial_tail_is_scanned() {
        val width=19
        val height=35
        for(pixel in 0 until width*height) {
            val scan=RasterAlphaScanner(width,500)
            scan.scanStrip(256,height) { target,y,rows ->
                target.fill(0)
                val local=pixel-y*width
                if(local in 0 until rows*width) target[local]=0x01000000
            }
            assertEquals("Single visible pixel $pixel",listOf(pixel%width,256+pixel/width,pixel%width,256+pixel/width),bounds(scan))
        }
    }

    @Test fun short_last_block_ignores_stale_pixels_outside_its_valid_rows() {
        val width=9
        val scan=RasterAlphaScanner(width,17)
        val reads=mutableListOf<Pair<Int,Int>>()
        scan.scanStrip(0,17) { target,y,rows ->
            reads+=y to rows
            // Dirty scratch past the requested rows must never count as pixels.
            target.fill(0xff000000.toInt())
            target.fill(0,0,width*rows)
            if(3 in y until y+rows) target[(3-y)*width+4]=0xff000000.toInt()
        }
        assertEquals(listOf(0 to 16,16 to 1),reads)
        assertEquals(listOf(4,3,4,3),bounds(scan))
    }

    @Test fun bounds_accumulate_across_strip_seam_without_treating_it_as_outer_edge() {
        val width=8
        val scan=RasterAlphaScanner(width,513)
        var reused: IntArray?=null
        for(stripTop in listOf(0,256,512)) {
            val stripHeight=minOf(256,513-stripTop)
            scan.scanStrip(stripTop,stripHeight) { target,y,rows ->
                if(reused==null) reused=target else assertSame(reused,target)
                target.fill(0)
                for(localY in 0 until rows) {
                    val globalY=stripTop+y+localY
                    if(globalY==255) target[localY*width+2]=0x01000000
                    if(globalY==256) target[localY*width+5]=0xff000000.toInt()
                }
            }
        }
        assertEquals(listOf(2,255,5,256),bounds(scan))
    }

    @Test fun pixels_on_all_four_outer_edges_remain_visible_to_the_verifier() {
        val width=23
        val height=35
        for((x,y) in listOf(0 to 17,22 to 17,11 to 0,11 to 34)) {
            val scan=RasterAlphaScanner(width,height)
            scan.scanStrip(0,height) { target,firstRow,rows ->
                target.fill(0)
                if(y in firstRow until firstRow+rows) target[(y-firstRow)*width+x]=0xff000000.toInt()
            }
            assertEquals(listOf(x,y,x,y),bounds(scan))
        }
    }

    @Test fun empty_strip_preserves_empty_bounds_and_existing_strip_bounds() {
        val scan=RasterAlphaScanner(3,300)
        scan.scanStrip(0,256) { target,_,_ -> target.fill(0x00ffffff) }
        assertEquals(listOf(3,300,-1,-1),bounds(scan))
        scan.scanStrip(256,1) { target,_,_ -> target.fill(0); target[1]=0x01000000 }
        scan.scanStrip(257,43) { target,_,_ -> target.fill(0) }
        assertEquals(listOf(1,256,1,256),bounds(scan))
    }

    @Test fun read_failure_propagates_so_caller_can_recycle_the_bitmap() {
        val failure=java.util.concurrent.CancellationException("cancelled read")
        val scan=RasterAlphaScanner(2,2)
        try {
            scan.scanStrip(0,2) { _,_,_ -> throw failure }
            fail("Read failures must propagate")
        } catch(actual: java.util.concurrent.CancellationException) {
            assertSame(failure,actual)
        }
    }

    @Test fun interruption_during_first_block_stops_before_a_second_native_read() {
        val scan=RasterAlphaScanner(4,32)
        var reads=0
        try {
            val failure=assertThrows(java.util.concurrent.CancellationException::class.java) {
                scan.scanStrip(0,32) { target,_,_ ->
                    reads++
                    target.fill(0)
                    if(reads==1) Thread.currentThread().interrupt()
                }
            }
            assertEquals("Obsolete raster proof",failure.message)
            assertEquals("Interrupted proofs must not start another native read",1,reads)
            assertTrue("Cancellation must preserve the interrupt flag",Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted() // Never leak the interrupt flag into another test.
        }
    }

    private fun bounds(scan: RasterAlphaScanner)=listOf(scan.left,scan.top,scan.right,scan.bottom)
}
