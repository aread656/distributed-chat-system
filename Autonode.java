import java.net.InetAddress;
import java.util.Random;

class Autonode extends Node{
    public Autonode(String ip, int port, String username){
        super(ip,port,username);
    }
    @Override
    public void start(){
        super.start();
        Thread robot = new Thread(this::generateMessages);
        robot.start();
    }
    private void generateMessages(){
        Random rand = new Random();
        System.out.println("Robot message generator started");
        while(true){
            try{
                Thread.sleep(20000);
                if (superpeer==null){
                    System.out.println("Robot waiting for superpeer");
                    continue;
                }
                if (remotenodes.isEmpty()){
                    System.out.println("Robot has no known remote nodes");
                    continue;
                }
                RemoteNode recipient = remotenodes.get(rand.nextInt(remotenodes.size()));
                System.out.println("Robot sending to " + recipient.address + ":" + recipient.port);
                sendToSuperpeer(new Message(recipient.address,recipient.port,"hello!"));
            }catch (InterruptedException e){
                System.getLogger(Node.class.getName()).log(System.Logger.Level.ERROR, (String) null, e);
                return;
            }
        }
    }
    public static void main(String[] args) {
        try {
            String ip = InetAddress.getLocalHost().getHostAddress();

            if (args.length != 2) {
                System.out.println("Usage: java Autonode <port> <username>");
                return;
            }

            int port = Integer.parseInt(args[0]);
            String username = args[1];

            Autonode node = new Autonode(ip, port, username);
            node.start();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
