import java.awt.BorderLayout;
import java.awt.event.*;
import java.net.InetAddress;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.*;

public class NodeGUI extends Thread {

	private String server = "127.0.0.1";
	private int port = 8080;
	private int nodePort = 5000;
	private String username = "User";
	private Node node;

	private boolean quit = false;

	private JFrame frame = new JFrame();

	private JTextField input = new JTextField();
	private JTextArea output = new JTextArea();
	private JButton button = new JButton("Send");
	private Set<String> seenMessages = ConcurrentHashMap.newKeySet();

	public void setPort(int p) { port = p; }
	public int getPort() { return port; }
	public void setServer(String s) { server = s; }
	public String getServer() { return server; }
	public void setNodePort(int p) { nodePort = p; }
	public int getNodePort() { return nodePort; }
	public void setUsername(String name) { username = name; }
	public String getUsername() { return username; }

	public void Start()
	{
		output.setEditable(false);
		button.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				Send();
			}
		});
		input.addKeyListener(new KeyListener() {
			@Override
			public void keyTyped(KeyEvent e) {
			}
			@Override
			public void keyPressed(KeyEvent e) {
			}
			@Override
			public void keyReleased(KeyEvent e) {
				if (e.getKeyCode() == KeyEvent.VK_ENTER)
					Send();
			}
		});

		frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

		frame.getContentPane().add(input, BorderLayout.NORTH);
		frame.getContentPane().add(output, BorderLayout.CENTER);
		frame.getContentPane().add(button, BorderLayout.SOUTH);

		frame.setSize(600, 400);
		frame.setVisible(true);

		String name = JOptionPane.showInputDialog(frame, "Enter your username:", username);
		if (name == null || name.trim().isEmpty()) return;
		username = name.trim();

		Write("Starting connection to " + server + ":" + port);
		try
		{
			String address = InetAddress.getLocalHost().getHostAddress();
			node = new Node(address, nodePort, username);
			node.start(); // keep CLI commands available in the launching terminal
			this.start(); // start listening thread
		}
		catch(Exception e)
		{
			e.printStackTrace();
			System.exit(1);
		}
	}

	public void Send() // send action
	{
		String msg = input.getText();
		input.setText("");
		if (msg.trim().isEmpty()) return;
		if (node == null || node.superpeer == null)
		{
			Write("Not connected to a superpeer yet.");
			return;
		}

		Node.Message message = node.new Message(node.superpeer.address,
				node.superpeer.port, msg, username);
		// Mark the local copy before the polling thread can print it twice.
		seenMessages.add(message.getId());
		node.broadcastChat(message);
		Write(username + ": " + msg);
	}

	public void Write(String msg)
	{
		output.append(msg + "\n");
	}

	public void run()
	{
		try
		{
			Thread.sleep(150);
			node.send(node.new Message(server, port, "register " + nodePort + " " + username));
			while(!quit)
			{
				for (Node.Message message : node.getMessageList())
				{
					boolean chat = message.getType() == MessageEnum.CHAT
							|| message.getType() == MessageEnum.REACTION;
					if (chat && seenMessages.add(message.getId()))
						Write(message.getId()+"|"+node.formatMessage(message));
				}
				Thread.sleep(500);
			}
		}
		catch(Exception e)
		{
			e.printStackTrace();
			quit = true;
		}
	}

	public static void main(String[] args)
	{
		NodeGUI gui = new NodeGUI();
		if (args.length > 0) gui.setNodePort(Integer.parseInt(args[0]));
		if (args.length > 1) gui.setUsername(args[1]);
		if (args.length > 2) gui.setServer(args[2]);
		if (args.length > 3) gui.setPort(Integer.parseInt(args[3]));
		gui.Start();
	}
}
